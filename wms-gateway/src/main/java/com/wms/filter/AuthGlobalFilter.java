package com.wms.filter;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Set;

/**
 * 网关统一鉴权前置过滤器（STEP-34）
 *
 * <p>微服务安全的第一道闸门：所有请求进网关后、路由到具体服务<strong>之前</strong>，
 * 先在这里校验 JWT。这是面试高频的「网关层认证 / 边界安全」实践——
 * 把认证从每个微服务里抽出来，集中到网关这个唯一入口。
 *
 * <p><b>设计原则（关键：零侵入、可回退）</b>
 * <ul>
 *   <li>网关只做<strong>校验</strong>，不做<strong>改写</strong>：校验通过后原样转发
 *       {@code Authorization} 头，下游微服务自己的 {@code JwtFilter}（来自 wms-common）仍会
 *       再次解析同一令牌并写入租户上下文。两套校验并存，但网关校验失败会直接在边界返回 401，
 *       下游根本收不到请求——既统一了认证策略，又保证「直连服务调试」也能用（开发期可绕过网关）。</li>
 *   <li>白名单与下游 {@code SecurityConfig.permitAll} 对齐：{@code /api/auth/login} 与
 *       {@code OPTIONS} 预检直接放行，避免把登录/跨域预检也挡在门外。</li>
 *   <li>密钥与 wms-common 的 {@code JwtUtil.SECRET} 保持一致（HMAC-SHA256，≥32 字节）。
 *       真实环境应抽成 Config Server / 环境变量统一注入，避免多服务各写一份漂移。</li>
 * </ul>
 *
 * <p><b>为什么返回 HTTP 401 而不是像下游那样 403？</b><br>
 * 语义上「未认证 / 令牌无效」= 401（Unauthorized），「已认证但无权限」= 403（Forbidden）。
 * 网关作为边界，统一把鉴权失败归为 401，并返回与项目 {@code Result} 一致结构的 JSON
 * （{@code {code:401,message,data:null}}），前端可据此跳转登录页。
 */
@Component
@Order(-2) // 早于路由过滤器（RequestRateLimiter order=1），在边界先拦截非法请求
public class AuthGlobalFilter implements GlobalFilter {

    /** 必须与 wms-common.security.JwtUtil.SECRET 完全一致 */
    private static final String SECRET = "wms-saas-2026-secret-key-please-change-in-prod-000000";
    private static final SecretKey KEY = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
    private static final String BEARER_PREFIX = "Bearer ";

    /** 白名单：登录接口 + CORS 预检（与下游 SecurityConfig.permitAll 对齐） */
    private static final Set<String> WHITELIST = Set.of("/api/auth/login");

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();

        // 1) 白名单 / CORS 预检：直接放行，让 globalcors 正常回 CORS 头
        if (WHITELIST.contains(request.getURI().getPath())
                || request.getMethod() == HttpMethod.OPTIONS) {
            return chain.filter(exchange);
        }

        // 2) 取 Bearer 令牌
        String auth = request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        if (auth == null || !auth.startsWith(BEARER_PREFIX)) {
            return unauthorized(exchange, "未提供认证令牌");
        }
        String token = auth.substring(BEARER_PREFIX.length());

        // 3) 校验签名 + 有效期；jjwt 在令牌被篡改 / 过期时抛异常
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(KEY)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            // 校验通过：原样转发（含 Authorization），下游 JwtFilter 会复用同一令牌。
            // 不额外注入 X-User-Id / X-Tenant-Id，保持下游「以令牌为准」的单一信任源。
            return chain.filter(exchange);
        } catch (Exception e) {
            return unauthorized(exchange, "令牌无效或已过期");
        }
    }

    /** 边界拒绝：返回 HTTP 401 + 项目统一结构 JSON（补 CORS 头，保证跨域前端可读到状态） */
    private Mono<Void> unauthorized(ServerWebExchange exchange, String msg) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(HttpStatus.UNAUTHORIZED);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        // 与网关 globalcors 的 allowedOrigins:'*' 保持一致，否则跨域前端读不到 401 body
        response.getHeaders().set(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "*");
        response.getHeaders().set(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS, "*");
        String body = "{\"code\":401,\"message\":\"" + msg + "\",\"data\":null}";
        DataBuffer buffer = response.bufferFactory().wrap(body.getBytes(StandardCharsets.UTF_8));
        return response.writeWith(Mono.just(buffer));
    }
}
