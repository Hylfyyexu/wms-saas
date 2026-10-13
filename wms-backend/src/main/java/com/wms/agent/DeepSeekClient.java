package com.wms.agent;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wms.common.BizException;
import com.wms.config.AgentLlmProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * DeepSeek / OpenAI 兼容协议的大模型客户端
 *
 * <p>这是 Agent 与外部大模型的唯一通道，负责把「历史消息 + 当前消息 + system 提示词 + 工具定义」
 * 发给大模型，并解析返回（普通文本回复 或 工具调用请求 tool_calls）。
 *
 * <p><b>协议（OpenAI 兼容）：</b>{@code POST {baseUrl}/chat/completions}
 * <pre>
 *   {
 *     "model": "...",
 *     "messages": [{role:"system"/"user"/"assistant"/"tool", content:"..."}],
 *     "tools": [{type:"function", function:{name,description,parameters}}],
 *     "temperature": 0.3,
 *     "max_tokens": 4000
 *   }
 * </pre>
 *
 * <p><b>返回解析：</b>
 * <pre>
 *   choices[0].message
 *     ├── .content            —— 普通文本回复
 *     └── .tool_calls[]       —— 模型想调工具，每项含 id / function.name / function.arguments
 * </pre>
 *
 * <p><b>为什么用 RestClient 而不是 RestTemplate？</b><br>
 * Spring 6.1 起 RestClient 是官方推荐的同步 HTTP 客户端，链式 API 比 RestTemplate 简洁，
 * 且项目已用 Spring 6.1.6（spring-boot 3.2.5），无需额外依赖。
 */
@Slf4j
@Component
public class DeepSeekClient {

    private final AgentLlmProperties props;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    public DeepSeekClient(AgentLlmProperties props, ObjectMapper objectMapper) {
        this.props = props;
        this.objectMapper = objectMapper;
        Duration timeout = parseTimeout(props.getTimeout());
        // 用 SimpleClientHttpRequestFactory 显式设置连接/读取超时，避免大模型接口慢时挂死线程
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout((int) timeout.toMillis());
        factory.setReadTimeout((int) timeout.toMillis());
        this.restClient = RestClient.builder()
                .baseUrl(props.getBaseUrl() == null ? "" : props.getBaseUrl())
                .defaultHeader("Authorization", "Bearer " + (props.getApiKey() == null ? "" : props.getApiKey()))
                .defaultHeader("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .requestFactory(factory)
                .build();
    }

    /**
     * 发起一次对话补全请求。
     *
     * @param messages  消息列表（[{role, content}]），已包含 system 提示词 + 历史 + 当前
     * @param tools     工具定义列表（可为空）
     * @param toolResult 若为"回填工具执行结果"的轮次，传此前模型的 tool_calls 供拼接；否则传 null
     * @return 大模型响应（含 content 和 toolCalls 两个维度）
     */
    public LlmResponse chat(List<Map<String, Object>> messages, List<Map<String, Object>> tools) {
        if (props.getBaseUrl() == null || props.getBaseUrl().isBlank()
                || props.getApiKey() == null || props.getApiKey().isBlank()) {
            throw new BizException(500, "AI-Agent 未配置（缺少 LLM_BASE_URL 或 AGENT_API_KEY）");
        }

        // 组装请求体
        Map<String, Object> requestBody = new java.util.HashMap<>();
        requestBody.put("model", props.getPrimaryModel());
        requestBody.put("messages", messages);
        requestBody.put("temperature", props.getTemperature());
        requestBody.put("max_tokens", props.getMaxTokens());
        if (tools != null && !tools.isEmpty()) {
            requestBody.put("tools", tools);
        }

        try {
            String reqJson = objectMapper.writeValueAsString(requestBody);
            log.debug("DeepSeek 请求: {}", reqJson);

            String respJson = restClient.post()
                    .uri("/chat/completions")
                    .body(requestBody)
                    .retrieve()
                    .body(String.class);

            if (respJson == null) {
                throw new BizException(500, "大模型返回为空");
            }
            log.debug("DeepSeek 响应: {}", respJson);
            return parseResponse(respJson);
        } catch (Exception e) {
            log.error("大模型调用失败", e);
            // 友好降级：不把底层异常细节暴露给前端（全局开发文档 §7.5 防坑）
            throw new BizException(500, "AI 服务暂时无法处理，请稍后再试");
        }
    }

    /**
     * 解析 chat/completions 响应 JSON。
     */
    private LlmResponse parseResponse(String json) throws JsonProcessingException {
        JsonNode root = objectMapper.readTree(json);
        JsonNode choices = root.path("choices");
        if (choices.isArray() && !choices.isEmpty()) {
            JsonNode message = choices.get(0).path("message");
            LlmResponse resp = new LlmResponse();
            // content 可能为 null（当模型返回纯工具调用时）
            resp.setContent(message.path("content").isNull() ? null : message.path("content").asText());

            // 解析 tool_calls
            JsonNode toolCalls = message.path("tool_calls");
            List<ToolCall> calls = new ArrayList<>();
            if (toolCalls.isArray()) {
                for (JsonNode tc : toolCalls) {
                    ToolCall call = new ToolCall();
                    call.setId(tc.path("id").asText());
                    call.setName(tc.path("function").path("name").asText());
                    call.setArguments(tc.path("function").path("arguments").asText());
                    calls.add(call);
                }
            }
            resp.setToolCalls(calls);

            // W2：解析 token 用量。DeepSeek/OpenAI 兼容协议在响应里带 usage 字段：
            //   {"usage":{"prompt_tokens":312,"completion_tokens":158,"total_tokens":470}}
            // 这是成本治理的数据来源 —— 没有它就无法回答"这个租户这个月烧了多少钱"。
            JsonNode usage = root.path("usage");
            if (!usage.isMissingNode() && !usage.isNull()) {
                resp.setPromptTokens(usage.path("prompt_tokens").asInt(0));
                resp.setCompletionTokens(usage.path("completion_tokens").asInt(0));
                resp.setTotalTokens(usage.path("total_tokens").asInt(0));
            }
            return resp;
        }
        // 兜底：无 choices
        throw new BizException(500, "大模型返回异常（无 choices）");
    }

    /**
     * 解析 "30s" 这类字符串为 Duration。
     */
    private Duration parseTimeout(String timeout) {
        if (timeout == null || timeout.isBlank()) {
            return Duration.ofSeconds(30);
        }
        String t = timeout.trim().toLowerCase();
        try {
            if (t.endsWith("s")) {
                return Duration.ofSeconds(Long.parseLong(t.substring(0, t.length() - 1)));
            }
            if (t.endsWith("ms")) {
                return Duration.ofMillis(Long.parseLong(t.substring(0, t.length() - 2)));
            }
            return Duration.ofSeconds(Long.parseLong(t));
        } catch (NumberFormatException e) {
            return Duration.ofSeconds(30);
        }
    }

    // ==================== 内部 DTO ====================

    /** 大模型响应 */
    @lombok.Data
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class LlmResponse {
        private String content;
        private List<ToolCall> toolCalls;

        // ---------- W2：token 用量（来自响应 usage 字段）----------
        /** 输入 token（system + 历史 + 当前消息 + 工具定义） */
        private Integer promptTokens;
        /** 输出 token（模型生成的回复/工具调用） */
        private Integer completionTokens;
        /** 合计 token */
        private Integer totalTokens;

        /** 合计用量；usage 缺失时返回 0（部分中转站不返回 usage） */
        public int usageTotal() {
            if (totalTokens != null && totalTokens > 0) {
                return totalTokens;
            }
            int p = promptTokens == null ? 0 : promptTokens;
            int c = completionTokens == null ? 0 : completionTokens;
            return p + c;
        }
    }

    /** 工具调用请求 */
    @lombok.Data
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class ToolCall {
        private String id;
        private String name;
        /** 工具参数 JSON 字符串，如 {"warehouseId":3001,"goodsCode":"SKU001"} */
        private String arguments;
    }
}