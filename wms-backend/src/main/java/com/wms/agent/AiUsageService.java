package com.wms.agent;

import com.wms.common.BizException;
import com.wms.config.AiUsageProperties;
import com.wms.entity.AiUsageLog;
import com.wms.mapper.AiUsageLogMapper;
import com.wms.tenant.TenantContext;
import com.wms.util.CurrentUserUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * AI 用量统计与租户配额（W2）
 *
 * <h3>要解决什么问题</h3>
 * 项目原有的 {@code @RequirePackage(AI_AGENT)} 切面解决的是「<b>有没有买 AI 套餐</b>」—— 那是<b>权限</b>。
 * 但 SaaS 真正的成本问题是「<b>这个租户这个月能烧多少钱</b>」。大模型按 token 计费，
 * 一个买了套餐的租户完全可以把配额用穿，导致平台倒贴。
 *
 * <h3>三层设计</h3>
 * <ol>
 *   <li><b>调用前预检</b>：读 Redis 里该租户当月累计 token，已超配额直接拒绝并给出友好提示
 *       （不发起真实调用 = 不产生费用）；</li>
 *   <li><b>调用后累加 + 落库</b>：从响应 usage 取真实 token，累加到 Redis 计数器（TTL 到月末），
 *       并把明细异步写入 {@code ai_usage_log}；</li>
 *   <li><b>预警</b>：用量达到配置比例时打 WARN 日志，便于运营在超额前介入。</li>
 * </ol>
 *
 * <h3>为什么用 Redis 计数而不是每次 SUM 数据库</h3>
 * 每次对话都要判断配额，若每次都跑 {@code SUM(total_tokens)}，
 * 用量表越大越慢（这张表是全站增长最快的表）。Redis 计数 O(1)，
 * 明细表只用于报表与对账 —— 典型的「热路径用缓存、冷路径用明细」分工。
 *
 * <h3>Redis 不可用时的取舍</h3>
 * 与限流一样采取<b>可用性优先</b>：Redis 异常时不阻断对话（放行），
 * 但会打 WARN。成本风险由「用量告警」和运营侧的账单监控兜底 ——
 * 不能因为缓存故障让整个 AI 功能不可用。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiUsageService {

    private static final String KEY_PREFIX = "agent:usage:";
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyyMM");

    private final StringRedisTemplate redisTemplate;
    private final AiUsageLogMapper usageLogMapper;
    private final AiUsageProperties props;

    /**
     * 调用前配额预检。
     *
     * @throws BizException 配额已用尽
     */
    public void checkQuota() {
        if (!props.isEnabled() || props.getMonthlyTokenQuota() <= 0) {
            return;
        }
        Long tenantId = TenantContext.getRequiredTenantId();
        long used = currentMonthUsed(tenantId);
        if (used >= props.getMonthlyTokenQuota()) {
            log.warn("[ai-usage] 租户 {} 本月 token 配额已用尽 used={} quota={}",
                    tenantId, used, props.getMonthlyTokenQuota());
            throw new BizException(429,
                    "本月 AI 用量已达套餐上限（" + props.getMonthlyTokenQuota()
                            + " tokens），请下月再试或联系客服升级套餐");
        }
    }

    /**
     * 校验单次对话累计用量是否超限（用于多轮工具调用循环内，防止单次请求失控）。
     *
     * @param chatTokensSoFar 本次对话已累计的 token
     */
    public void checkSingleChatBudget(int chatTokensSoFar) {
        if (!props.isEnabled() || props.getMaxTokensPerChat() <= 0) {
            return;
        }
        if (chatTokensSoFar > props.getMaxTokensPerChat()) {
            log.warn("[ai-usage] 单次对话 token 超限 {} > {}", chatTokensSoFar, props.getMaxTokensPerChat());
            throw new BizException(429, "本次对话消耗过大已中断，请把问题拆分成更小的请求");
        }
    }

    /**
     * 记录一次大模型调用的用量。
     *
     * <p>同时做三件事：① Redis 累计（供下次预检）；② 明细异步落库；③ 预警日志。
     *
     * @param scene    场景标识，如 AGENT_CHAT
     * @param model    模型名
     * @param response 模型响应（取 usage）
     * @param latencyMs 调用耗时
     * @param success  是否成功
     * @param errorMsg 失败原因（可空）
     */
    public void record(String scene, String model, DeepSeekClient.LlmResponse response,
                       long latencyMs, boolean success, String errorMsg) {
        if (!props.isEnabled()) {
            return;
        }
        int prompt = response == null || response.getPromptTokens() == null ? 0 : response.getPromptTokens();
        int completion = response == null || response.getCompletionTokens() == null ? 0 : response.getCompletionTokens();
        int total = response == null ? 0 : response.usageTotal();

        Long tenantId = TenantContext.getTenantId();
        if (tenantId == null) {
            // 无租户上下文（内部任务/测试）时不计数，避免污染统计
            return;
        }
        BigDecimal cost = estimateCost(prompt, completion);

        // ① Redis 累计
        accumulate(tenantId, total);

        // ② 明细落库
        AiUsageLog entity = new AiUsageLog();
        entity.setTenantId(tenantId);
        entity.setUserId(currentUserId());
        entity.setModel(model);
        entity.setScene(scene);
        entity.setPromptTokens(prompt);
        entity.setCompletionTokens(completion);
        entity.setTotalTokens(total);
        entity.setCost(cost);
        entity.setLatencyMs((int) latencyMs);
        entity.setSuccess(success ? 1 : 0);
        entity.setErrorMsg(truncate(errorMsg, 480));
        persist(entity);

        // ③ 预警
        warnIfNearQuota(tenantId);
    }

    /** 当前租户本月已用 token */
    public long currentMonthUsed(Long tenantId) {
        try {
            String v = redisTemplate.opsForValue().get(key(tenantId));
            return v == null ? 0L : Long.parseLong(v);
        } catch (Exception e) {
            log.warn("[ai-usage] 读取用量失败，放行本次调用 tenantId={}", tenantId, e);
            return 0L;
        }
    }

    /** 用量概览（供运营/租户查看） */
    public Map<String, Object> summary() {
        Long tenantId = TenantContext.getRequiredTenantId();
        long used = currentMonthUsed(tenantId);
        long quota = props.getMonthlyTokenQuota();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("month", LocalDate.now().format(MONTH));
        m.put("usedTokens", used);
        m.put("monthlyQuota", quota);
        m.put("remainingTokens", quota <= 0 ? -1 : Math.max(0, quota - used));
        m.put("usedPercent", quota <= 0 ? 0
                : Math.round(used * 1000.0 / quota) / 10.0);
        m.put("estimatedCost", estimateCost(clampToInt(used), 0));
        return m;
    }

    // ==================== 内部方法 ====================

    private void accumulate(Long tenantId, int tokens) {
        if (tokens <= 0) {
            return;
        }
        try {
            String key = key(tenantId);
            Long cur = redisTemplate.opsForValue().increment(key, tokens);
            // 首次写入时设置 TTL 到本月末，避免 key 永久堆积
            if (cur != null && cur == tokens) {
                redisTemplate.expire(key, untilEndOfMonth());
            }
        } catch (Exception e) {
            log.warn("[ai-usage] 累加用量失败 tenantId={} tokens={}", tenantId, tokens, e);
        }
    }

    /**
     * 用量明细落库。
     *
     * <p>刻意做得「不可能失败影响业务」：捕获所有异常只打 WARN。
     * 用量统计属于旁路能力，绝不能因为它写库失败就让用户的对话报错。
     */
    private void persist(AiUsageLog entity) {
        try {
            usageLogMapper.insert(entity);
        } catch (Exception e) {
            log.warn("[ai-usage] 用量落库失败 tenantId={}", entity.getTenantId(), e);
        }
    }

    private BigDecimal estimateCost(int promptTokens, int completionTokens) {
        double cost = promptTokens / 1000.0 * props.getPromptPricePer1k()
                + completionTokens / 1000.0 * props.getCompletionPricePer1k();
        return BigDecimal.valueOf(cost).setScale(6, RoundingMode.HALF_UP);
    }

    private void warnIfNearQuota(Long tenantId) {
        long quota = props.getMonthlyTokenQuota();
        if (quota <= 0) {
            return;
        }
        long used = currentMonthUsed(tenantId);
        // 只在刚跨过阈值的区间内告警一次（按 10% 区间，避免每次调用都刷日志）
        double ratio = (double) used / quota;
        if (ratio >= props.getWarnRatio() && ratio < 1.0) {
            long bucket = (long) (ratio * 10);
            long lastBucket = (long) (Math.max(0, ratio - 0.01) * 10);
            if (bucket != lastBucket) {
                log.warn("[ai-usage] 租户 {} AI 用量已达 {}%（{} / {} tokens），预计成本 ¥{}",
                        tenantId, Math.round(ratio * 100), used, quota,
                        estimateCost(clampToInt(used), 0));
            }
        }
    }

    /** 把 long 用量安全收敛到 int（成本估算只需数量级，不需要精确到个位） */
    private int clampToInt(long v) {
        return v > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) v;
    }

    private String key(Long tenantId) {
        return KEY_PREFIX + tenantId + ":" + LocalDate.now().format(MONTH);
    }

    /** 距离本月末的剩余时长 + 1 秒，保证跨月自动归零 */
    private Duration untilEndOfMonth() {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime end = now.toLocalDate().withDayOfMonth(now.toLocalDate().lengthOfMonth())
                .atTime(23, 59, 59);
        return Duration.between(now, end).plusSeconds(1);
    }

    private Long currentUserId() {
        Long userId = CurrentUserUtil.getUserId();
        return userId != null ? userId : TenantContext.getTenantId();
    }

    private String truncate(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() <= max ? s : s.substring(0, max);
    }
}
