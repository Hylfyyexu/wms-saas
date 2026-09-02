package com.wms.agent;

import com.wms.common.BizException;
import com.wms.config.AgentLlmProperties;
import com.wms.dto.ChatRequest;
import com.wms.entity.AgentChatRecord;
import com.wms.mapper.AgentChatRecordMapper;
import com.wms.tenant.TenantContext;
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

    /**
     * 处理一次对话。
     */
    public ChatResponse chat(ChatRequest req) {
        Long tenantId = TenantContext.getRequiredTenantId();
        Long userId = currentUserId();

        // 1. 用户消息入 Redis 记忆
        chatMemory.append(req.getSessionId(), "user", req.getMessage());

        // 2. 组装消息：system + 历史 + 当前
        List<Map<String, Object>> messages = new ArrayList<>();
        messages.add(systemPrompt(tenantId));
        messages.addAll(chatMemory.load(req.getSessionId()));

        // 3. 发起对话 + tool_calls 循环
        StringBuilder trace = new StringBuilder();
        boolean usedTools = false;
        String reply = "";
        List<Map<String, Object>> tools = toolRegistry.getToolSchemas();

        int rounds = props.getMaxToolRounds() == null ? 5 : props.getMaxToolRounds();
        for (int i = 0; i < rounds; i++) {
            DeepSeekClient.LlmResponse response = deepSeekClient.chat(messages, tools);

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
                String result = toolExecutor.execute(call.getName(), call.getArguments());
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
        return new ChatResponse(reply, usedTools, traceStr);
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
                - query_stock_in(inNo, status)：查入库单。
                - create_stock_in(warehouseCode, source, items)：创建入库单草稿。items=[{skuCode, quantity}]。
                - create_stock_out(warehouseCode, type, items)：创建出库单草稿。items=[{skuCode, quantity}]。

                典型任务（补货判断）：
                用户说"查XX库存，低于安全库存就补货" → 你先 query_inventory 拿库存，若 availableQuantity < safetyStock，
                则计算补货量（建议补到安全库存），再 create_stock_in 生成入库单，最后用中文告诉用户结果。

                规则：
                1. 始终用中文回答，简洁清晰。
                2. 涉及金额/数量，必须给出具体数字。
                3. 工具查不到数据时，如实告诉用户"未找到"，不要编造。
                4. 一次对话可连续调用多个工具（如先查库存再建单），不要一次性跳过必要步骤。
                5. 你只能操作当前租户的数据，不要提及或查询其他租户。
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
     * 当前用户 ID。一期从 JWT 可取真实 userId，此处简化为从租户上下文推导。
     * 说明：Agent 会话由租户管理员/操作员使用，操作员 ID 用租户 ID 占位，
     * 后续可在 JwtFilter 注入 SecurityContext 后改为真实用户 ID（见遗留项）。
     */
    private Long currentUserId() {
        return TenantContext.getRequiredTenantId();
    }
}