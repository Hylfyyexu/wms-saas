package com.wms.security;

import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import com.wms.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Collections;
import java.util.List;

/**
 * JWT 认证过滤器
 *
 * <p>这是<b>多租户隔离的入口开关</b>。每个请求进来，这个过滤器先执行：
 * <ol>
 *   <li>从请求头 <code>Authorization: Bearer &lt;token&gt;</code> 取出 Token</li>
 *   <li>解析 Token，校验合法性</li>
 *   <li>把 userId / tenantId / roleId 写进 TenantContext（ThreadLocal）</li>
 *   <li>放行，让 Controller 处理业务</li>
 *   <li>请求结束，finally 里清空 TenantContext（防线程池串租户）</li>
 * </ol>
 *
 * <p><b>为什么用 OncePerRequestFilter 而不是普通 Filter？</b><br>
 * 继承它的过滤器确保在一次请求里只执行一次（即使被多次转发），避免重复设置租户上下文。
 *
 * <p><b>逻辑细节：</b>
 * <ul>
 *   <li>没有 Token 的请求（如登录接口）：不设置租户上下文，直接放行。
 *       SecurityConfig 会控制哪些接口必须登录，这里只负责"有 Token 就解析并设置租户"。</li>
 *   <li>Token 过期/非法：这里不抛异常（会破坏响应格式），而是记录并放行。
 *       具体哪些接口要鉴权由 SpringSecurity 的授权规则管，这里只管填充租户上下文。</li>
 *   <li>用 try-finally 确保 finally 一定清空 ThreadLocal。</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JwtFilter extends OncePerRequestFilter {

    private static final String AUTH_HEADER = "Authorization";
    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtUtil jwtUtil;

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String token = extractToken(request);
        if (StringUtils.hasText(token)) {
            try {
                Claims claims = jwtUtil.parseToken(token);
                Long tenantId = claims.get("tenantId", Long.class);
                Long userId = claims.get("userId", Long.class);
                Long roleId = claims.get("roleId", Long.class);
                // 关键：把租户写进 ThreadLocal，后续 Mybatis-Plus 拦截器会用它拼 SQL
                TenantContext.setTenantId(tenantId);
                // 把 userId / roleId 存到 request attribute，Controller 里通过
                // @RequestAttribute 或 SecurityContextHolder 取，避免污染 ThreadLocal
                request.setAttribute("userId", userId);
                request.setAttribute("roleId", roleId);

                // 【关键】把认证信息写进 SecurityContextHolder，
                // 否则 Spring Security 的 anyRequest().authenticated() 会把请求判为未认证返回 403。
                // 这里 token 已通过 jwtUtil 校验，直接构造已认证的 Authentication 对象。
                String username = claims.get("username", String.class);
                // 以 userId 为 principal，roleId 为唯一权限标识（后面权限切面用）
                List<SimpleGrantedAuthority> authorities = Collections.singletonList(
                        new SimpleGrantedAuthority("ROLE_" + (roleId == null ? "" : roleId)));
                UsernamePasswordAuthenticationToken authentication =
                        new UsernamePasswordAuthenticationToken(username, null, authorities);
                // setDetails 存 userId，方便 Controller 取当前登录人
                authentication.setDetails(userId);
                SecurityContextHolder.getContext().setAuthentication(authentication);
            } catch (Exception e) {
                // Token 非法/过期，记日志但不中断请求（让 Security 的授权规则决定）
                log.debug("Token 解析失败: {}", e.getMessage());
            }
        }

        try {
            filterChain.doFilter(request, response);
        } finally {
            // 绝对要清空，否则线程池复用会串租户
            TenantContext.clear();
            // 同样清空 SecurityContext，防止认证信息在 Tomcat 线程池复用间残留
            SecurityContextHolder.clearContext();
        }
    }

    /** 从请求头提取 Bearer Token */
    private String extractToken(HttpServletRequest request) {
        String header = request.getHeader(AUTH_HEADER);
        if (StringUtils.hasText(header) && header.startsWith(BEARER_PREFIX)) {
            return header.substring(BEARER_PREFIX.length());
        }
        return null;
    }
}
