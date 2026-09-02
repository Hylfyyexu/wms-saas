package com.wms.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 角色权限注解（F5 越权拦截的「角色维度」补充）
 *
 * <p>多租户拦截器解决的是「数据维度」的隔离（tenant_id 行级），
 * 但「功能维度」的角色权限（谁能调哪个接口）要靠本注解 + {@code RolePermissionAspect} 实现。
 * 标注在 Controller 类或方法上，声明允许访问的角色编码数组：
 *
 * <pre>
 *   // 类级：整个租户管理模块仅平台管理员可访问
 *   &#64;RequireRole(RoleCodes.PLATFORM)
 *   public class TenantController { ... }
 *
 *   // 方法级优先于类级（与 @RequirePackage 的解析规则一致）
 * </pre>
 *
 * <p>与 {@code @RequirePackage} 的区别：
 * <ul>
 *   <li>@RequirePackage：按「租户购买的套餐」控制功能开关（如盘点是否开放）</li>
 *   <li>@RequireRole：按「当前登录用户的角色」控制操作权限（如只有租户管理员能建账号）</li>
 * </ul>
 *
 * @see com.wms.aspect.RolePermissionAspect
 */
@Documented
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface RequireRole {

    /**
     * 允许访问的角色编码（sys_role.role_code），如 PLATFORM / TENANT_ADMIN / OPERATOR。
     * 当前登录用户的角色编码命中任意一个即放行。
     */
    String[] value();
}
