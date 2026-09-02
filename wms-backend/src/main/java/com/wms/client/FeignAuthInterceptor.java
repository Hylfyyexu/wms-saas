package com.wms.client;

import com.wms.tenant.TenantContext;
import feign.RequestInterceptor;
import feign.RequestTemplate;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.util.StringUtils;

/**
 * Feign 请求拦截器（STEP-31）——服务间调用透传鉴权与租户上下文。
 *
 * <p><b>为什么必须透传？</b><br>
 * 多租户隔离靠 JWT 里的 tenantId：本服务收到网关转发的请求后，JwtFilter 解析出 tenantId 写进
 * TenantContext；当本服务再通过 Feign 调下游服务时，必须把这个 JWT（和 Tenant-Id）继续往下传，
 * 否则下游服务拿不到租户上下文，要么鉴权失败（403），要么查错租户数据（越权）。
 *
 * <p><b>透传优先级：</b>优先取原始 HttpServletRequest 的 <code>Authorization</code> / <code>Tenant-Id</code>
 * 头（保证与用户请求完全一致）；缺失时退化用 TenantContext 里的 tenantId 补 Tenant-Id。
 */
@Slf4j
@Configuration
public class FeignAuthInterceptor implements RequestInterceptor {

    @Override
    public void apply(RequestTemplate template) {
        ServletRequestAttributes attrs = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        String auth = null;
        String tenant = null;
        if (attrs != null) {
            HttpServletRequest request = attrs.getRequest();
            auth = request.getHeader("Authorization");
            tenant = request.getHeader("Tenant-Id");
        }
        // 退化：请求上下文拿不到时，用线程级租户上下文兜底
        if (!StringUtils.hasText(tenant)) {
            Long tid = TenantContext.getTenantId();
            if (tid != null) {
                tenant = tid.toString();
            }
        }

        if (StringUtils.hasText(auth)) {
            template.header("Authorization", auth);
        }
        if (StringUtils.hasText(tenant)) {
            template.header("Tenant-Id", tenant);
        }
    }
}
