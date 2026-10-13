package com.wms.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * AI 调用用量记录（W2），对应 ai_usage_log 表
 *
 * <p><b>为什么要单独记这张表？</b><br>
 * SaaS 的核心成本问题不是「有没有买 AI 套餐」（那是<b>权限</b>，由
 * {@code @RequirePackage} 切面解决），而是「<b>这个租户这个月烧了多少钱</b>」（这是<b>成本</b>）。
 * 大模型按 token 计费，没有逐次用量记录就无法回答：
 * <ul>
 *   <li>哪个租户在用、用得多不多、值不值得继续服务；</li>
 *   <li>哪类问题最耗 token（提示词或工具定义是否臃肿）；</li>
 *   <li>成本趋势与异常（某天突然翻十倍 = 可能被刷）。</li>
 * </ul>
 * 有了这张表才能做配额、定价与成本告警。
 */
@Data
@TableName("ai_usage_log")
public class AiUsageLog {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    private Long tenantId;

    private Long userId;

    /** 会话 ID，便于把一次对话的多轮调用串起来 */
    private String sessionId;

    /** 实际使用的模型名 */
    private String model;

    /** 调用来源：AGENT_CHAT 智能助手对话 / 其他 AI 功能 */
    private String scene;

    /** 输入 token */
    private Integer promptTokens;

    /** 输出 token */
    private Integer completionTokens;

    /** 合计 token */
    private Integer totalTokens;

    /** 估算成本（元），按模型单价 × token 计算 */
    private java.math.BigDecimal cost;

    /** 本次调用耗时（毫秒） */
    private Integer latencyMs;

    /** 调用是否成功：1 成功 0 失败 */
    private Integer success;

    /** 失败原因（截断存储） */
    private String errorMsg;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;
}
