package com.wms.annotation;

import com.wms.common.PermissionCodes;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 套餐功能权限注解（D-003）
 *
 * <p>打在 Controller 类或方法上，标记该接口需要哪个功能码才能访问。
 * 由 {@code PackagePermissionAspect} 拦截校验：当前租户的套餐权限列表里
 * 不包含指定功能码时，抛 403「当前套餐不支持此功能」。
 *
 * <p><b>与 Spring Security {@code @PreAuthorize} 的区别：</b><br>
 * {@code @PreAuthorize} 管「你是谁」（角色/RBAC），本注解管「你租户买了什么」（套餐）。
 * 两层独立：先用 Security 校验角色，再用本切面校验套餐。
 *
 * <p><b>使用示例：</b>
 * <pre>{@code
 * @RestController
 * @RequestMapping("/api/stocktaking")
 * @RequirePackage(PermissionCodes.STOCKTAKING)  // 类级别：所有方法都要 STOCKTAKING
 * public class StocktakingController { ... }
 * }</pre>
 *
 * <p>也可以打在单个方法上，只保护该方法。
 *
 * @see com.wms.aspect.PackagePermissionAspect
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
public @interface RequirePackage {

    /**
     * 所需功能码。
     *
     * <p>建议传 {@link PermissionCodes} 常量，便于全局检索 + 编译期校验。
     */
    String value() default PermissionCodes.BASIC;
}