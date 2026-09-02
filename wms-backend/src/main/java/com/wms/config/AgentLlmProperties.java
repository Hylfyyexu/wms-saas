package com.wms.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * AI-Agent 大模型配置（D-015 决策）
 *
 * <p>读取 application.yml 里的 {@code agent.llm.*} 前缀配置。
 *
 * <p><b>为什么做成 @ConfigurationProperties 而不是 @Value？</b><br>
 * 这个配置有 8 个字段（provider/base-url/api-key/primary-model/...），用 @Value 要写 8 个注解
 * 且无法整体校验；@ConfigurationProperties 绑定成一个对象，集中管理、易读、易做默认值。
 *
 * <p><b>provider 固定 openai-compatible：</b><br>
 * 所有国内 API 中转站（如 lingzhanai.top）都兼容 OpenAI 的 /v1/chat/completions 协议。
 * 换厂商时只改 LLM_BASE_URL 和 AGENT_API_KEY 两个环境变量，代码零改动。
 */
@Data
@Component
@ConfigurationProperties(prefix = "agent.llm")
public class AgentLlmProperties {

    /** 服务商类型，固定 openai-compatible（OpenAI 兼容协议） */
    private String provider = "openai-compatible";

    /** API 基础地址，如 https://lingzhanai.top/v1（不含 /chat/completions） */
    private String baseUrl;

    /** API Key */
    private String apiKey;

    /** 主模型，日常任务（便宜） */
    private String primaryModel = "deepseek-v4-flash";

    /** 降级模型，复杂推理自动降级（保证效果） */
    private String fallbackModel = "deepseek-v3.2";

    /** 单次生成最大 token 数 */
    private Integer maxTokens = 4000;

    /** 温度：仓储场景要稳定可预期，不放飞 creativity */
    private Double temperature = 0.3;

    /** HTTP 超时 */
    private String timeout = "30s";

    /** 工具调用最大轮次，防死循环（全局开发文档 §7.5） */
    private Integer maxToolRounds = 5;
}