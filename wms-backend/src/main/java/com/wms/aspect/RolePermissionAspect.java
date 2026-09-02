package com.wms.aspect;

import com.wms.annotation.RequireRole;
import com.wms.common.BizException;
import com.wms.entity.SysRole;
import com.wms.mapper.SysRoleMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.lang.reflect.Method;

/**
 * 角色权限 AOP 切面（配合 {@link RequireRole}）
 *
 * <p>命中带 @RequireRole 注解的 Controller 方法时：
 * <ol>
 *   <li>从当前请求的 attribute 取 roleId（JwtFilter 解析 Token 后写入）</li>
 *   <li>按 roleId 查 sys_role 拿 role_code</li>
 *   <li>方法级注解优先（覆盖类级），取允许的角色编码数组</li>
 *   <li>当前角色编码命中任意一个 → 放行；否则抛 403</li>
 * </ol>
 *
 * <p>为什么用 request attribute 而不是 SecurityContext？
 * 两种都可以，但 JwtFilter 已经顺手把 userId/roleId 放进了 request attribute，
 * 直接读取最直接，避免再解析 ROLE_ 前缀的 Authority。
 */
@Slf4j
@Aspect
@Component
@RequiredArgsConstructor
public class RolePermissionAspect {

    private final SysRoleMapper roleMapper;

    /**
     * 拦截所有带 @RequireRole 的 Controller 方法。
     * 切点写法与 PackagePermissionAspect 保持一致（方法级 + 类级注解均可命中）。
     */
    @Around("execution(* com.wms.controller..*(..)) && (@annotation(requireRole) || @within(requireRole))")
    public Object checkRole(ProceedingJoinPoint joinPoint, RequireRole requireRole) throws Throwable {
        Long roleId = currentRoleId();
        if (roleId == null) {
            log.warn("角色校验：未从请求上下文取到 roleId，拒绝访问 {}", joinPoint.getSignature());
            throw new BizException(403, "无权限执行此操作");
        }

        SysRole role = roleMapper.selectById(roleId);
        String currentCode = role == null ? null : role.getRoleCode();

        String[] allowedCodes = resolveRequiredRoles(joinPoint, requireRole);
        for (String code : allowedCodes) {
            if (code.equals(currentCode)) {
                return joinPoint.proceed();
            }
        }

        log.warn("角色校验失败：当前角色 {} 不允许访问 {}（允许: {}）",
                currentCode, joinPoint.getSignature(), String.join(",", allowedCodes));
        throw new BizException(403, "当前角色无权限执行此操作");
    }

    /** 方法级注解优先于类级注解（与 @RequirePackage 解析规则一致） */
    private String[] resolveRequiredRoles(ProceedingJoinPoint joinPoint, RequireRole classLevel) {
        MethodSignature signature = (MethodSignature) joinPoint.getSignature();
        Method method = signature.getMethod();
        RequireRole methodLevel = method.getAnnotation(RequireRole.class);
        return methodLevel != null ? methodLevel.value() : classLevel.value();
    }

    /** 从 request attribute 取 JwtFilter 写入的 roleId */
    private Long currentRoleId() {
        ServletRequestAttributes attrs =
                (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attrs == null) {
            return null;
        }
        Object roleId = attrs.getRequest().getAttribute("roleId");
        return roleId instanceof Long l ? l : null;
    }
}
