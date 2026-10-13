package com.wms.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wms.common.BizException;
import com.wms.config.AgentLlmProperties;
import com.wms.dto.ChatRequest;
import com.wms.entity.AgentChatRecord;
import com.wms.mapper.AgentChatRecordMapper;
import com.wms.tenant.TenantContext;
import com.wms.util.CurrentUserUtil;
import com.wms.vo.ChatResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Agent 编排主流程（全局开发文档 §7.1，STEP-11 核心）
 *
 * <p>负责一次对话的完整编排：
 * <pre>
 *   用户消息
 *     → 读 Redis 历史记忆（ChatMemoryService）
 *     → 组装 [system 提示词 + 历史 + 当前消息]
 *     → 调 DeepSeek（携带全部工具定义）
 *     → 若模型返回 tool_calls：
 *          逐条执行工具（ToolExecutor）→ 把工具结果作为 role=tool 消息回填
 *          → 再次调 DeepSeek（让模型基于工具结果组织回复）
 *          → 循环直到模型给出纯文本回复（maxToolRounds 上限，防死循环）
 *     → 返回最终回复
 *     → 落库 agent_chat_record + 写回 Redis 记忆
 * </pre>
 *
 * <p><b>为什么 tool 结果要作为消息回填而不是直接拼进回复？</b><br>
 * OpenAI 兼容协议规定：工具执行后要把结果作为 {@code role:tool} 的消息追加进 messages，
 * 再让模型继续推理，模型才能"看到"工具结果并据此组织回复。这是 function-call 的标准握手协议。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AgentService {

    private final DeepSeekClient deepSeekClient;
    private final ChatMemoryService chatMemory;
    private final ToolExecutor toolExecutor;
    private final ToolRegistry toolRegistry;
    private final AgentChatRecordMapper chatRecordMapper;
    private final AgentLlmProperties props;
    /** W1：待确认写操作的一次性令牌存储 */
    private final PendingConfirmService pendingConfirmService;
    /** W2：token 用量统计与租户配额 */
    private final AiUsageService aiUsageService;
    private final ObjectMapper objectMapper;

    /**
     * 处理一次对话。
     */
    public ChatResponse chat(ChatRequest req) {
        Long tenantId = TenantContext.getRequiredTenantId();
        Long userId = currentUserId();

        // 1. 用户消息入 Redis 记忆
        chatMemory.append(req.getSessionId(), "user", req.getMessage());

        // 1.5 W2：成本配额预检 —— 超额直接拒绝，不发起真实调用（不产生费用）
        aiUsageService.checkQuota();

        // 2. 组装消息：system + 历史 + 当前
        List<Map<String, Object>> messages = new ArrayList<>();
        messages.add(systemPrompt(tenantId));
        messages.addAll(chatMemory.load(req.getSessionId()));

        // 3. 发起对话 + tool_calls 循环
        StringBuilder trace = new StringBuilder();
        boolean usedTools = false;
        String reply = "";
        List<Map<String, Object>> tools = toolRegistry.getToolSchemas();
        // W1：收集本次对话产生的待确认写操作（取最早一个返回给前端）
        ChatResponse.PendingConfirm pending = null;
        // W2：本次对话累计 token，用于单次对话预算校验
        int chatTokens = 0;

        int rounds = props.getMaxToolRounds() == null ? 5 : props.getMaxToolRounds();
        for (int i = 0; i < rounds; i++) {
            long callStart = System.currentTimeMillis();
            DeepSeekClient.LlmResponse response;
            try {
                response = deepSeekClient.chat(messages, tools);
            } catch (RuntimeException e) {
                // W2：失败调用也记一笔（token 可能已产生，且失败率本身是要监控的指标）
                aiUsageService.record("AGENT_CHAT", props.getPrimaryModel(), null,
                        System.currentTimeMillis() - callStart, false, e.getMessage());
                throw e;
            }
            // W2：记录本次调用用量（Redis 累计 + 明细落库 + 预警）
            aiUsageService.record("AGENT_CHAT", props.getPrimaryModel(), response,
                    System.currentTimeMillis() - callStart, true, null);
            chatTokens += response.usageTotal();
            aiUsageService.checkSingleChatBudget(chatTokens);

            // 情况A：模型直接回复文本（无工具调用）→ 结束
            if (response.getToolCalls() == null || response.getToolCalls().isEmpty()) {
                reply = response.getContent();
                break;
            }

            // 情况B：模型要求调工具
            usedTools = true;
            // 先把模型这条"带 tool_calls 的消息"追加进 messages（协议要求）
            messages.add(assistantToolMessage(response.getToolCalls()));

            // 逐条执行工具，结果作为 role=tool 消息追加
            for (DeepSeekClient.ToolCall call : response.getToolCalls()) {
                log.info("Agent 调用工具: {} 参数: {}", call.getName(), call.getArguments());
                trace.append(call.getName()).append(" -> ");
                String result = toolExecutor.execute(call.getName(), call.getArguments(), req.getSessionId());
                // 写操作被挂起时，从工具结果里取出令牌与预览
                if (pending == null) {
                    pending = extractPendingConfirm(result, call.getName());
                }
                messages.add(toolResultMessage(call.getId(), call.getName(), result));
            }
            // 下一轮继续调模型（模型看到工具结果后给最终回复或再调工具）
        }

        // 4. 兜底：循环结束还没拿到回复（超出轮次）
        if (reply == null || reply.isBlank()) {
            reply = usedTools
                    ? "我已完成工具操作，但结果生成回复时超时了，请再问一次确认结果。"
                    : "抱歉，我暂时无法处理这个问题，请稍后再试。";
        }

        // 5. 落库（user + assistant 各一条）+ 写回 Redis
        chatMemory.append(req.getSessionId(), "assistant", reply);
        saveRecord(tenantId, userId, req.getSessionId(), "user", req.getMessage());
        saveRecord(tenantId, userId, req.getSessionId(), "assistant", reply);

        String traceStr = trace.length() > 0 ? trace.substring(0, trace.length() - 4) : "";
        return new ChatResponse(reply, usedTools, traceStr, pending);
    }

    /**
     * 用户确认后执行被挂起的写操作（W1）。
     *
     * <p>流程：消费一次性令牌（原子 GETDEL，天然防重放）→ 取出模型原始参数 →
     * 执行真实写入 → 把结果写回会话记忆，让后续对话知道这笔操作已完成。
     *
     * @param confirmToken 对话响应里返回的令牌
     * @return 执行结果说明（中文），直接展示给用户
     */
    public String confirm(String confirmToken) {
        PendingConfirmService.PendingAction action = pendingConfirmService.consume(confirmToken);
        if (action == null) {
            // 令牌不存在 / 已被使用 / 已过期 —— 三种情况用户看到的是同一句提示
            throw new BizException("确认已失效（可能已执行过或超过 5 分钟），请重新发起该操作");
        }

        String result = toolExecutor.executeConfirmed(action.getToolName(), action.getArguments());

        // 把"已确认执行"的结果写回会话记忆，保持上下文连贯
        String sessionId = action.getSessionId();
        if (sessionId != null && !sessionId.isBlank()) {
            String summary = "（系统）用户已确认执行操作：" + action.getPreview() + "，执行结果：" + result;
            chatMemory.append(sessionId, "assistant", summary);
        }
        log.info("[agent-confirm] 用户确认执行 tool={} token={}", action.getToolName(), confirmToken);
        return result;
    }

    /** 从工具返回的 JSON 里提取待确认信息；不是待确认结果则返回 null */
    private ChatResponse.PendingConfirm extractPendingConfirm(String toolResultJson, String toolName) {
        try {
            JsonNode root = objectMapper.readTree(toolResultJson == null ? "{}" : toolResultJson);
            JsonNode data = root.path("data");
            if (!data.path("pendingConfirm").asBoolean(false)) {
                return null;
            }
            String token = data.path("confirmToken").asText(null);
            if (token == null || token.isBlank()) {
                return null;
            }
            return new ChatResponse.PendingConfirm(
                    token,
                    toolName,
                    data.path("preview").asText(""),
                    data.path("expiresInSeconds").asInt(300));
        } catch (Exception e) {
            log.warn("[agent] 解析待确认结果失败: {}", e.getMessage());
            return null;
        }
    }

    // ==================== 内部方法 ====================

    /**
     * system 提示词：定义 Agent 身份 + 引导仓储任务 + 强调租户隔离。
     */
    private Map<String, Object> systemPrompt(Long tenantId) {
        String content = """
                你是「电商仓储 SaaS-WMS」的智能仓储助手，帮租户管理库存、生成出入库单。

                你能用这些工具：
                - query_inventory(warehouseCode, skuCode)：查某仓库某商品库存。返回 totalQuantity 在库、availableQuantity 可用、safetyStock 安全库存。
                - query_goods(skuCode)：查商品安全库存。
                - query_inventory_log(skuCode?, warehouseCode?, changeType?, days?)：查库存流水（默认最近30天）。用于滞销/盘点/告警分析。logs 每项含 changeType(IN/OUT/ADJUST/FREEZE/UNFREEZE)、changeQty、refNo 关联单号、createTime。
                - query_stock_in(inNo?, status?)：查入库单。
                - query_stock_out(outNo?, type?, status?)：查出库单。type 含 SALES/PICK/DAMAGE/TRANSFER。
                - create_stock_in(warehouseCode, source, items)：创建入库单草稿。items=[{skuCode, quantity}]。
                - create_stock_out(warehouseCode, type, items)：创建出库单草稿。items=[{skuCode, quantity}]。
                - get_low_stock_skus(warehouseCode?)：一次列出所有库存低于安全库存的 SKU。返回 availableQuantity 可用、safetyStock 安全库存、shortageQuantity 缺货量。补货分析优先用它，不要逐个 sku 调用。
                - generate_bi_report()：生成结构化库存运营分析报告（KPI/各仓库存/滞销TOP/动销率/低库存预警 + 补货滞销建议）。用户要"库存报告/运营分析"时优先用。
                - forecast_sales(days?, topN?)：基于出库流水做销量预测，返回各商品的日均出库、未来7天预测量 predictedNext7、趋势 trend(up上升/down下降/flat持平)。用户问"哪些好卖/备多少货"时用。
                - search_knowledge(keyword)：按关键词检索本租户的商品（名称/SKU）与订单（买家/单号/地址/备注），返回命中列表作为回答依据。用户问具体商品或买家订单时先检索再答。

                典型任务：
                1. 补货判断：用户说"查XX库存，低于安全库存就补货" → 先 query_inventory 拿库存，若 availableQuantity < safetyStock，
                   计算补货量（建议补到安全库存），再 create_stock_in 生成入库单，最后用中文告诉用户结果。
                2. 低库存盘点（推荐）：用户说"哪些商品要补货/库存预警" → 直接 get_low_stock_skus() 拿缺货清单，按 shortageQuantity 从大到小排序汇报。
                3. 滞销分析：用户问"哪些商品滞销" → 对每个 SKU 调 query_inventory_log(skuCode=...) ，
                   工具会直接返回 daysSinceLastChange（距最近一次动销天数）和 slowMovingHint（预警等级），直接引用即可，不要自己算日期。
                   阈值（D-014）：>=60天红色预警（清仓/下架），>=30天黄色预警（促销/调价），daysSinceLastChange 为 null 表示从未动销。
                   也可配合 get_low_stock_skus 判断"既滞销又低库存"的反常项（正常滞销应该库存高）。
                4. 盘点建议：对近期完全无流水的商品，建议安排盘点核对账实。
                5. 出库追踪：用户问出库情况 → query_stock_out 查单，可按状态筛选。
                6. 报表生成：用户说"给我一份库存报告/分析一下仓库运营" → generate_bi_report() 拿到结构化数据，转述成中文报告（含 KPI、各仓库存、滞销与低库存预警、补货建议），用具体数字说话。
                7. 销量预测：用户问"哪些商品好卖、下周备多少货" → forecast_sales(days=30) 拿到预测，按 predictedNext7 从大到小汇报备货量，并点出 trend=up 的爆品、trend=down 的需关注项。
                8. 知识检索：用户问某个具体商品或买家订单 → search_knowledge(keyword) 检索，基于返回的商品/订单列表回答；检索不到就如实说"未找到"，不要编造。

                规则：
                1. 始终用中文回答，简洁清晰。
                2. 涉及金额/数量，必须给出具体数字。
                3. 工具查不到数据时，如实告诉用户"未找到"，不要编造。
                4. 一次对话可连续调用多个工具（如先查库存再建单），不要一次性跳过必要步骤。
                5. 你只能操作当前租户的数据，不要提及或查询其他租户。
                6. **写操作必须等用户确认**：create_stock_in / create_stock_out 调用后不会立即生效，
                   系统会返回 pendingConfirm 与操作预览。你必须把预览如实转述给用户并请他确认，
                   **绝对不要声称"已创建成功/已完成"**。用户确认后才由系统执行。
                7. 参数被拒绝时（返回 invalidArgs），按 errors 里的说明修正参数后重试一次；
                   不要用同样的错误参数反复调用。
                """;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("role", "system");
        m.put("content", content);
        return m;
    }

    /** 组装带 tool_calls 的 assistant 消息（协议要求回填） */
    private Map<String, Object> assistantToolMessage(List<DeepSeekClient.ToolCall> calls) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("role", "assistant");
        m.put("content", null);
        List<Map<String, Object>> toolCalls = new ArrayList<>();
        for (DeepSeekClient.ToolCall c : calls) {
            Map<String, Object> tc = new LinkedHashMap<>();
            tc.put("id", c.getId());
            tc.put("type", "function");
            Map<String, Object> fn = new LinkedHashMap<>();
            fn.put("name", c.getName());
            fn.put("arguments", c.getArguments());
            tc.put("function", fn);
            toolCalls.add(tc);
        }
        m.put("tool_calls", toolCalls);
        return m;
    }

    /** 组装 role=tool 的工具执行结果消息 */
    private Map<String, Object> toolResultMessage(String toolCallId, String name, String result) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("role", "tool");
        m.put("tool_call_id", toolCallId);
        m.put("name", name);
        m.put("content", result);
        return m;
    }

    /** 落库一条聊天记录 */
    private void saveRecord(Long tenantId, Long userId, String sessionId, String role, String content) {
        AgentChatRecord record = new AgentChatRecord();
        record.setTenantId(tenantId);
        record.setUserId(userId);
        record.setSessionId(sessionId);
        record.setRole(role);
        record.setContent(content);
        chatRecordMapper.insert(record);
    }

    /**
     * 当前用户 ID。优先取 JWT 真实 userId（JwtFilter 放入 SecurityContext details，
     * 经 {@link com.wms.util.CurrentUserUtil} 读取）；无安全上下文时回退为租户 ID 占位。
     */
    private Long currentUserId() {
        Long userId = CurrentUserUtil.getUserId();
        return userId != null ? userId : TenantContext.getRequiredTenantId();
    }
}