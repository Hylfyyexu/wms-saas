package com.wms.aspect;

import com.wms.annotation.RequirePackage;
import com.wms.common.BizException;
import com.wms.entity.Tenant;
import com.wms.entity.TenantPackage;
import com.wms.mapper.TenantMapper;
import com.wms.mapper.TenantPackageMapper;
import com.wms.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.stereotype.Component;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 套餐功能权限 AOP 切面（D-003）
 *
 * <p>这是 D-003 决策的落地：当请求命中带 {@link RequirePackage} 注解的 Controller 方法时，
 * 校验当前租户的套餐是否包含该功能码，不包含则拒绝（403）。
 *
 * <p><b>核心校验流程：</b>
 * <pre>
 *   1. 取当前线程租户 ID（TenantContext）
 *   2. 查租户 → 取 packageId
 *   3. 查套餐 → 解析 permissionJson 为功能码集合
 *   4. 方法级注解优先（覆盖类级），取目标功能码
 *   5. 功能码在集合内 → 放行；不在 → 抛 403 BizException
 * </pre>
 *
 * <p><b>平台管理员绕过：</b><br>
 * 平台管理员（PLATFORM 角色）的 tenantId 为 null（见 TenantContext 注释），此时直接放行。
 * 平台管理员本来就要能访问所有租户数据，套餐限制不应卡住他们。
 *
 * <p><b>方法级 > 类级 的优先级：</b><br>
 * 如果 Controller 类标了 @RequirePackage("BASIC")，某个方法标了 @RequirePackage("STOCKTAKING")，
 * 则该方法按 STOCKTAKING 校验，其他方法按 BASIC 校验。便于「一个 Controller 大部分免费，
 * 少量高级功能"这种场景（如未来 StocktakingController 加一个 AI 报表接口）。
 *
 * <p><b>为什么用 @Around 而不是 @Before？</b><br>
 * @Around 可以在抛异常时统一包装日志，@Before 拿不到 joinPoint.proceed() 的执行结果。
 * 这里用 @Around + 异常包装，写法更规范。
 */
@Slf4j
@Aspect
@Component
@RequiredArgsConstructor
public class PackagePermissionAspect {

    private final TenantMapper tenantMapper;
    private final TenantPackageMapper tenantPackageMapper;

    /**
     * 拦截所有带 @RequirePackage 注解的方法（方法级优先，其次类级）。
     * execution(* com.wms.controller..*(..)) && @annotation(...) ||
     * @within(com.wms.annotation.RequirePackage) && execution(...)
     */
    @Around("execution(* com.wms.controller..*(..)) && (@annotation(requirePackage) || @within(requirePackage))")
    public Object checkPackagePermission(ProceedingJoinPoint joinPoint, RequirePackage requirePackage) throws Throwable {
        // 1. 平台管理员 / 未识别租户场景直接放行
        Long tenantId = TenantContext.getTenantId();
        if (tenantId == null) {
            log.debug("套餐校验：当前线程无租户上下文（平台管理员），放行");
            return joinPoint.proceed();
        }

        // 2. 方法级注解优先于类级注解
        String requiredCode = resolveRequiredCode(joinPoint, requirePackage);
        if (requiredCode == null) {
            // 没有注解约束，放行（理论上不会到这里，因为切点已限定带注解）
            return joinPoint.proceed();
        }

        // 3. 查租户套餐
        Tenant tenant = tenantMapper.selectById(tenantId);
        if (tenant == null || tenant.getPackageId() == null) {
            log.warn("套餐校验：租户 {} 不存在或未配置套餐", tenantId);
            throw new BizException(403, "当前租户未配置套餐，无法访问");
        }

        TenantPackage pkg = tenantPackageMapper.selectById(tenant.getPackageId());
        if (pkg == null || pkg.getStatus() == null || pkg.getStatus() != 1) {
            log.warn("套餐校验：租户 {} 套餐 {} 已停用或不存在", tenantId, tenant.getPackageId());
            throw new BizException(403, "当前套餐已停用，无法访问");
        }

        // 4. 解析 permissionJson（形如 ["BASIC","STOCKTAKING"]）→ 功能码集合
        Set<String> grantedCodes = parsePermissionJson(pkg.getPermissionJson());
        if (!grantedCodes.contains(requiredCode)) {
            log.warn("套餐校验：租户 {} 套餐 {} 缺少功能码 {}，已授予 {}",
                    tenantId, pkg.getCode(), requiredCode, grantedCodes);
            throw new BizException(403, "当前套餐不支持此功能");
        }

        log.debug("套餐校验通过：租户 {} 套餐 {} 功能码 {}",
                tenantId, pkg.getCode(), requiredCode);
        return joinPoint.proceed();
    }

    /**
     * 解析实际生效的功能码：
     * <ol>
     *   <li>如果方法上有 @RequirePackage，用方法上的</li>
     *   <li>否则用类上的 @RequirePackage（@within）</li>
     *   <li>都没有 → 返回 null（视为放行）</li>
     * </ol>
     */
    private String resolveRequiredCode(ProceedingJoinPoint joinPoint, RequirePackage classLevel) {
        MethodSignature signature = (MethodSignature) joinPoint.getSignature();
        Method method = signature.getMethod();
        RequirePackage methodLevel = method.getAnnotation(RequirePackage.class);
        if (methodLevel != null) {
            return methodLevel.value();
        }
        return classLevel != null ? classLevel.value() : null;
    }

    /**
     * 把 permissionJson 字符串解析为功能码集合。
     *
     * <p>为避免引入 fastjson/jackson 依赖（pom 里目前只有 spring-web 自带的 jackson-databind），
     * 这里手写最小解析：剥离 [{...}] 后按逗号分割、去引号、去空白。
     *
     * <p><b>为什么不用 JSON 库？</b><br>
     * JSON 数组里都是简单字符串，没有嵌套和转义，手写解析 5 行代码就够。
     * 引 spring 的 ObjectMapper 反而引入 1MB+ 依赖，且要用 try-catch 包装，
     * 对这种简单格式是过度设计。
     *
     * <p><b>输入示例：</b>{@code ["BASIC","STOCKTAKING","AI_AGENT"]}
     * <p><b>异常输入：</b>{@code null} / {@code ""} / {@code "[]"} → 返回空集合
     */
    private Set<String> parsePermissionJson(String json) {
        if (json == null || json.isBlank()) {
            return Collections.emptySet();
        }
        // 去掉首尾的 [] 和空白
        String trimmed = json.trim();
        if (!trimmed.startsWith("[") || !trimmed.endsWith("]")) {
            log.warn("套餐权限 JSON 格式异常（非数组）：{}", json);
            return Collections.emptySet();
        }
        String body = trimmed.substring(1, trimmed.length() - 1).trim();
        if (body.isEmpty()) {
            return Collections.emptySet();
        }

        Set<String> result = new HashSet<>();
        // 按逗号分割，逐项去引号去空白
        List<String> items = Arrays.asList(body.split(","));
        for (String raw : items) {
            String item = raw.trim();
            if (item.isEmpty()) {
                continue;
            }
            // 去掉首尾的英文双引号（permission_json 用标准 JSON 字符串）
            if (item.length() >= 2 && item.startsWith("\"") && item.endsWith("\"")) {
                item = item.substring(1, item.length() - 1);
            }
            if (!item.isEmpty()) {
                result.add(item);
            }
        }
        return result;
    }
}