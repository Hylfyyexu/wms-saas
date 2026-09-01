package com.wms.tenant;

import com.wms.common.BizException;

/**
 * 租户上下文（全项目隔离的核心）
 *
 * <p>用 {@link ThreadLocal} 在当前请求线程里保存「当前登录用户属于哪个租户」。
 * 每个请求进来时由过滤器写入，请求结束清空。
 *
 * <p><b>为什么必须用 ThreadLocal？</b><br>
 * 一个请求在 Tomcat 的一个线程里执行，ThreadLocal 让这个线程上的所有代码
 * （Controller → Service → Mapper）都能拿到同一个 tenantId，实现"一次请求一个租户上下文"。
 * 而不用在每个方法参数里手动传 tenantId——那会污染所有方法签名。
 *
 * <p><b>为什么必须用后 remove()？</b><br>
 * Tomcat 是线程池复用的：请求 A 处理完，线程可能被复用去处理请求 B。
 * 如果不 remove，请求 A 的 tenantId 会残留在线程里，导致<b>请求 B 串到 A 的租户</b>——
 * 这是最危险的数据泄露。所以 finally 里必须 remove。
 *
 * <p><b>设计点：</b>
 * <ul>
 *   <li>平台管理员 tenantId 为 null —— 平台管理员操作全局数据（租户、套餐），
 *       不需要租户隔离，此时 getTenantId() 返回 null。</li>
 *   <li>提供 getRequiredTenantId()，业务表操作必须用它——租户数据为空就抛异常，
 *       防止"平台账号误操作业务数据"或"漏配租户导致查全库"。</li>
 * </ul>
 */
public class TenantContext {

    /** 用私有静态变量持有，避免误用 Spring 管理的单例（ThreadLocal 是线程维度，不该是 Bean） */
    private static final ThreadLocal<Long> TENANT_ID_HOLDER = new ThreadLocal<>();

    private TenantContext() {
    }

    /** 设置当前线程的租户 ID（由 JwtFilter 登录后调用） */
    public static void setTenantId(Long tenantId) {
        TENANT_ID_HOLDER.set(tenantId);
    }

    /** 获取当前租户 ID，平台管理员可能为 null */
    public static Long getTenantId() {
        return TENANT_ID_HOLDER.get();
    }

    /**
     * 获取当前租户 ID，业务表操作必须用这个。
     * 若为 null（平台账号没配租户）直接抛异常，防止漏隔离导致越权。
     */
    public static Long getRequiredTenantId() {
        Long tenantId = TENANT_ID_HOLDER.get();
        if (tenantId == null) {
            throw new BizException(401, "未识别到租户上下文，无法访问租户数据");
        }
        return tenantId;
    }

    /** 请求结束必须调用，防止线程池复用导致串租户 */
    public static void clear() {
        TENANT_ID_HOLDER.remove();
    }
}
