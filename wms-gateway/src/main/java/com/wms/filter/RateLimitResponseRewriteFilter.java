package com.wms.filter;

import org.reactivestreams.Publisher;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.http.server.reactive.ServerHttpResponseDecorator;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;

/**
 * STEP-35：网关限流 429 响应体改写（项目统一 JSON + Retry-After）。
 *
 * <p>Spring Cloud Gateway 的 {@code RequestRateLimiter} 在超额时只调用
 * {@code response.setComplete()}，返回 <strong>HTTP 429 + 空 body</strong>。
 * 这对前端不友好：拿不到结构化错误、也拿不到 {@code Retry-After}，难以做退避提示。
 *
 * <p><b>做法（响应装饰器模式）</b><br>
 * 本过滤器 {@code @Order(0)}，介于 {@code AuthGlobalFilter}(-2) 与 route filter
 * {@code RequestRateLimiter}(order=1) 之间执行：在请求链里先把响应包成
 * {@link ServerHttpResponseDecorator}。当限流器随后调用
 * {@code decorator.setComplete()} 时，我们的 override 检测到状态码为 429，
 * 改写为「项目统一结构 JSON + Retry-After + CORS 头」；非 429 的
 * {@code setComplete/writeWith} 一律透传，对正常流量零影响。
 *
 * <p><b>为什么 @Order(0) 而不是更高</b><br>
 * 装饰器必须在限流器<strong>执行之前</strong>安装到 exchange（限流器调
 * {@code setComplete} 时才会落到我们的 override 上）。AuthGlobalFilter 在 -2，
 * 限流器在 1，所以 0 是最稳妥的位置——晚于鉴权、早于限流。
 *
 * <p><b>关于 Retry-After</b><br>
 * HTTP 语义里 429 应携带 {@code Retry-After}（秒数或 HTTP-date）告诉客户端何时可重试。
 * 令牌桶 {@code replenishRate=10}/s ≈ 100ms 即可补 1 个令牌，这里保守写 1 秒，
 * 与 STEP-33 的令牌补充速率兼容。
 */
@Component
@Order(0)
public class RateLimitResponseRewriteFilter implements GlobalFilter {

    /** Retry-After 头：建议客户端等多少秒再试；与 STEP-33 replenishRate=10/s 兼容（≈100ms 补 1 令牌，1s 保守） */
    private static final String RETRY_AFTER_SECONDS = "1";
    /** 429 响应体：项目 Result 结构 code/message/data，与 STEP-34 AuthGlobalFilter 的 401 体一致 */
    private static final String RATE_LIMITED_BODY =
            "{\"code\":429,\"message\":\"请求过于频繁，请稍后重试\",\"data\":null}";

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpResponse original = exchange.getResponse();
        ServerHttpResponseDecorator decorated = new ServerHttpResponseDecorator(original) {
            @Override
            public Mono<Void> setComplete() {
                // 限流器路径：状态已被限流器设成 429，这里改写为 JSON body
                if (HttpStatus.TOO_MANY_REQUESTS.equals(original.getStatusCode())) {
                    return writeRateLimitedJson(original);
                }
                return super.setComplete();
            }

            @Override
            public Mono<Void> writeWith(Publisher<? extends DataBuffer> body) {
                // 防御性：万一限流器未来改成 writeWith 而非 setComplete，这里也兜底
                if (HttpStatus.TOO_MANY_REQUESTS.equals(original.getStatusCode())) {
                    // 消费上游 body 防资源泄漏，再写我们的 JSON
                    return Flux.from(body).then(writeRateLimitedJson(original));
                }
                return super.writeWith(body);
            }
        };
        // 把带装饰器的 exchange 传给后续过滤器，限流器调 setComplete 时即命中我们的 override
        return chain.filter(exchange.mutate().response(decorated).build());
    }

    /** 真正写 429 JSON body + Retry-After + CORS 头（写到原 response，未经过装饰器避免递归） */
    private Mono<Void> writeRateLimitedJson(ServerHttpResponse response) {
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        response.getHeaders().set(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS);
        // 跨域前端可读：与 STEP-34 AuthGlobalFilter 的 401 CORS 处理对齐
        response.getHeaders().set(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "*");
        response.getHeaders().set(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS, "*");
        DataBuffer buffer = response.bufferFactory()
                .wrap(RATE_LIMITED_BODY.getBytes(StandardCharsets.UTF_8));
        return response.writeWith(Mono.just(buffer));
    }
}