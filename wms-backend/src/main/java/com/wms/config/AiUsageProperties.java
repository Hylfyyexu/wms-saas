package com.wms.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * AI 成本治理配置（W2）
 *
 * <p>读取 {@code agent.usage.*}。把配额与单价做成配置而不是硬编码，
 * 是因为它们会随供应商调价、套餐调整而变化 —— 改环境变量即可，不用重新发版。
 */
@Data
@Component
@ConfigurationProperties(prefix = "agent.usage")
public class AiUsageProperties {

    /** 是否启用用量记录与配额校验 */
    private boolean enabled = true;

    /** 每租户每月 token 配额；<=0 表示不限制 */
    private long monthlyTokenQuota = 2_000_000L;

    /** 单次对话允许消耗的最大 token（含多轮工具调用累计），超出即中断，防单次请求失控 */
    private int maxTokensPerChat = 60_000;

    /**
     * 输入 token 单价（元 / 千 token）。
     * 默认取 DeepSeek 量级的价格，换模型时改配置即可。
     */
    private double promptPricePer1k = 0.001;

    /** 输出 token 单价（元 / 千 token） */
    private double completionPricePer1k = 0.002;

    /** 配额预警比例：用到该比例时打 WARN 日志，便于提前干预 */
    private double warnRatio = 0.8;

    /** 用量明细是否异步落库（true 不阻塞对话主链路） */
    private boolean asyncPersist = true;
}
