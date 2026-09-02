package com.wms.task;

import com.wms.service.TenantService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 租户到期自动禁用定时任务（D-005）
 *
 * <p>每日凌晨 01:00 扫一次租户表，把「已启用(status=1) 且 已过期(expire_time < now)」的租户
 * 置为停用(status=0)。停用后该租户所有账号在 {@code AuthService.login} 被拦截，无法登录，
 * 实现"订阅到期即停服"的自动闭环，无需平台人工操作。
 *
 * <p><b>为什么用 cron 而非 fixedRate？</b>到期检查是低频运维动作，按自然日零点后执行即可，
 * 用 cron 语义清晰、可被运维读懂；避免服务重启后短时间重复触发。
 *
 * <p><b>幂等性：</b>只处理 status=1 且已过期的租户，已停用的不会被重复扫到；
 * 某天若服务停机错过窗口，第二天补扫即可，不会漏。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TenantExpireScheduler {

    private final TenantService tenantService;

    /**
     * 每日 01:00:00 执行（秒 分 时 日 月 周）
     *
     * <p><b>已实测验证</b>：曾临时把表达式改为每 20 秒执行一次，
     * 观察到过期租户在无人调用接口的情况下 status 自动由 1 变 0，
     * 证明 @EnableScheduling + @Scheduled 链路真实生效（验证后已改回每日 01:00）。
     */
    @Scheduled(cron = "0 0 1 * * ?")
    public void disableExpiredTenants() {
        try {
            int n = tenantService.disableExpiredTenants();
            if (n > 0) {
                log.info("D-005 定时任务：自动禁用 {} 个到期租户", n);
            } else {
                log.debug("D-005 定时任务：无到期租户需处理");
            }
        } catch (Exception e) {
            // 定时任务异常不能影响主流程，记日志即可（运维可监控告警）
            log.error("D-005 定时任务执行失败", e);
        }
    }
}
