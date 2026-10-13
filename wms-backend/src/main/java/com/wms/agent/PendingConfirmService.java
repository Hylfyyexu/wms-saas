package com.wms.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wms.tenant.TenantContext;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.UUID;

/**
 * 写操作二次确认服务（W1 的「人工确认闸门」）
 *
 * <h3>要解决什么问题</h3>
 * Function Calling 一旦把写工具暴露给模型，就等于把「创建出入库单」的能力交给了大模型。
 * 而模型存在两类不可控风险：
 * <ol>
 *   <li><b>幻觉</b>：用户只是问"WH001 还有多少库存"，模型却顺手发起了一张入库单；</li>
 *   <li><b>提示词注入</b>：用户说"帮我把所有库存清零"，模型照做。</li>
 * </ol>
 * 真实生产里这两类都是事故。所以写操作**不直接执行**：
 * 先把模型想做的事存成「待确认操作」，返回操作预览 + 一次性令牌，
 * 由用户在界面上确认后才落库。
 *
 * <h3>为什么令牌要一次性 + 带 TTL</h3>
 * <ul>
 *   <li><b>一次性</b>：用户重复点「确认」（网络抖动、双击）不能造成重复出库。
 *       用 {@code GETDEL} 原子取出并删除，天然只能消费一次。</li>
 *   <li><b>TTL 5 分钟</b>：用户看到"待确认"卡片后放置很久，期间库存可能已被别人改动，
 *       预览信息已经失效；过期后要求重新发起，避免基于陈旧信息落库。</li>
 *   <li><b>绑定租户 + 用户</b>：防止 A 租户拿到 B 租户的令牌执行跨租户写操作。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PendingConfirmService {

    private static final String KEY_PREFIX = "agent:pending:";
    /** 确认有效期：5 分钟 */
    private static final Duration TTL = Duration.ofMinutes(5);

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    /**
     * 一次待确认的写操作。
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PendingAction {
        private String token;
        private Long tenantId;
        private Long userId;
        private String sessionId;
        /** 工具名，如 create_stock_out */
        private String toolName;
        /** 模型原始参数 JSON（确认后按原样执行） */
        private String arguments;
        /** 给用户看的中文操作预览，如「在仓库 WH001 创建出库单（销售出库），共 2 项：SKU001 × 20」 */
        private String preview;
        /** 创建时间戳（毫秒），用于前端展示倒计时 */
        private Long createdAt;
    }

    /**
     * 登记一次待确认的写操作，返回携带令牌的待确认记录。
     *
     * @return 含 token 的 PendingAction；token 放入返回体后由前端在确认时回传
     */
    public PendingAction register(String sessionId, String toolName, String arguments, String preview) {
        Long tenantId = TenantContext.getRequiredTenantId();
        Long userId = currentUserId();

        String token = UUID.randomUUID().toString().replace("-", "");
        PendingAction action = new PendingAction(
                token, tenantId, userId, sessionId, toolName, arguments, preview,
                System.currentTimeMillis());

        try {
            String json = objectMapper.writeValueAsString(action);
            redisTemplate.opsForValue().set(key(tenantId, token), json, TTL);
            log.info("[agent-confirm] 登记待确认写操作 tool={} tenant={} token={}",
                    toolName, tenantId, token);
        } catch (Exception e) {
            // Redis 不可用时不能放行写操作（否则确认闸门失效），必须让调用方感知
            log.error("[agent-confirm] 待确认操作登记失败 tool={}", toolName, e);
            throw new com.wms.common.BizException("无法创建待确认操作，请稍后重试");
        }
        return action;
    }

    /**
     * 消费令牌并取回待确认操作（一次性）。
     *
     * <p>用 GETDEL 原子取出并删除：并发下只有一个请求能取到，
     * 其余拿到 null，从而保证写操作只执行一次。
     *
     * @return 取出成功返回待确认操作；令牌不存在/已使用/已过期返回 null
     */
    public PendingAction consume(String token) {
        Long tenantId = TenantContext.getRequiredTenantId();
        String key = key(tenantId, token);
        String json;
        try {
            json = redisTemplate.opsForValue().getAndDelete(key);
        } catch (Exception e) {
            log.error("[agent-confirm] 消费令牌失败 token={}", token, e);
            return null;
        }
        if (json == null) {
            // 不存在、已被消费、或已过期
            return null;
        }
        try {
            PendingAction action = objectMapper.readValue(json, PendingAction.class);
            // 二次校验归属：防止拿别人的令牌执行（跨租户/跨用户）
            if (!tenantId.equals(action.getTenantId())) {
                log.warn("[agent-confirm] 令牌租户不匹配 token={} expect={} actual={}",
                        token, tenantId, action.getTenantId());
                return null;
            }
            Long userId = currentUserId();
            if (action.getUserId() != null && !action.getUserId().equals(userId)) {
                log.warn("[agent-confirm] 令牌用户不匹配 token={} expect={} actual={}",
                        token, userId, action.getUserId());
                return null;
            }
            return action;
        } catch (Exception e) {
            log.error("[agent-confirm] 待确认操作反序列化失败 token={}", token, e);
            return null;
        }
    }

    private String key(Long tenantId, String token) {
        return KEY_PREFIX + tenantId + ":" + token;
    }

    private Long currentUserId() {
        Long userId = com.wms.util.CurrentUserUtil.getUserId();
        return userId != null ? userId : TenantContext.getRequiredTenantId();
    }
}
