package com.wms.filter;

import io.micrometer.observation.Observation;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.handler.TracingObservationHandler;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.annotation.Order;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import reactor.util.context.ContextView;

/**
 * 网关链路追踪 MDC 注入（STEP-37）——把本次请求的 traceId 放进日志 MDC。
 *
 * <p><b>职责边界（重要）：本 Filter 只负责写 MDC，不负责传播。</b><br>
 * 一开始我写了个「自己 newSpan + 注入 traceparent 头」的版本，结果发现两个坑：
 * <ol>
 *   <li><b>SCG 自带 tracing</b>：只要引入 actuator + micrometer-tracing，Spring Cloud Gateway 的
 *       {@code ObservedRequestHttpHeadersFilter} 就会自动创建 client span 并把
 *       <code>traceparent</code> 头注入下游，我手动设的值会被它覆盖。</li>
 *   <li><b>WebFlux 不进 ThreadLocal</b>：server observation 通过 Reactor Context 传播，
 *       所以 <code>tracer.currentSpan()</code> 恒为 null，导致我的 Filter 每次都
 *       <code>nextSpan()</code> 新开一根 —— 网关日志里的 traceId 与发给下游的 traceId 对不上，
 *       链路追踪等于白做。</li>
 * </ol>
 * 正确做法：<b>不自己造 span</b>，直接从 Spring 已经建好的 server observation 里读 traceId，
 * 保证「网关日志打印的 traceId」==「SCG 注入下游的 traceparent 里的 traceId」。
 *
 * <p><b>为什么不能删掉这个 Filter？</b><br>
 * WebFlux 响应式架构下 Spring Boot 不会自动把 traceId 写进 MDC（Servlet 服务会）。
 * 不写 MDC，网关日志里 %X{traceId} 就是空的，出问题只能看到半条链。
 *
 * <p><b>执行顺序：</b>{@code @Order(-10)} 早于鉴权(-2)、限流(1)，
 * 保证 401 / 429 这些被拦截的请求日志也带 traceId —— 排查时最有价值的恰恰是失败请求。
 */
@Slf4j
@Component
@Order(-10)
public class TraceMdcGlobalFilter implements GlobalFilter {

    /** MDC key，与 application.yml 里 %X{traceId} / %X{spanId} 一一对应 */
    private static final String MDC_TRACE_ID = "traceId";
    private static final String MDC_SPAN_ID = "spanId";
    /** 取不到链路上下文时的占位符，避免日志里出现空括号难以分辨 */
    private static final String NONE = "-";

    /**
     * Spring 把 server observation 存在 exchange 的 attributes 里，但它的 key 常量
     * {@code ServerHttpObservationFilter.CURRENT_OBSERVATION_CONTEXT_ATTRIBUTE} 是 private 的，
     * 外部拿不到，所以这里用「类全名 + .currentObservation」字面量直接取（与源码常量值一致）。
     */
    private static final String CURRENT_OBSERVATION_ATTR =
            "org.springframework.web.filter.reactive.ServerHttpObservationFilter.currentObservation";

    /**
     * micrometer 把 observation 放进 Reactor Context 时用的 key
     * （对应 {@code ObservationThreadLocalAccessor.KEY}，这里写字面量避免依赖内部类常量）。
     */
    private static final String OBSERVATION_CONTEXT_KEY = "micrometer.observation";

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();

        // 【关键点】WebFlux 里 observation 不在 ThreadLocal、也不在 exchange attributes，
        // 而是由 ServerHttpObservationFilter 通过 contextWrite 放到【Reactor Context】里，
        // 所以必须用 deferContextual 才能读到它；直接在方法体里取 ThreadLocal 恒为 null。
        return Mono.deferContextual(ctxView -> {
            String traceId = NONE;
            String spanId = NONE;

            Observation observation = findObservation(exchange, ctxView);
            if (observation != null) {
                TracingObservationHandler.TracingContext tracingContext =
                        observation.getContext().get(TracingObservationHandler.TracingContext.class);
                if (tracingContext != null && tracingContext.getSpan() != null) {
                    Span span = tracingContext.getSpan();
                    traceId = span.context().traceId();
                    spanId = span.context().spanId();
                }
            }

            MDC.put(MDC_TRACE_ID, traceId);
            MDC.put(MDC_SPAN_ID, spanId);
            log.info("[TRACE] {} {} -> traceId={} spanId={}",
                    request.getMethod(), request.getURI().getPath(), traceId, spanId);

            // Netty 线程是复用的，必须清理 MDC，否则下一条请求会串到别人的 traceId
            return chain.filter(exchange)
                    .doFinally(signal -> {
                        MDC.remove(MDC_TRACE_ID);
                        MDC.remove(MDC_SPAN_ID);
                    });
        });
    }

    /**
     * 按优先级找 server observation：
     * ① Reactor Context（WebFlux 下真正生效的路径）；
     * ② exchange attributes 的约定 key；
     * ③ 按类型遍历兜底。
     * 三级兜底是为了 Spring 升级改了内部实现时不会静默失效。
     */
    private Observation findObservation(ServerWebExchange exchange, ContextView ctxView) {
        Object fromContext = ctxView.getOrDefault(OBSERVATION_CONTEXT_KEY, null);
        if (fromContext instanceof Observation observation) {
            return observation;
        }
        Object attr = exchange.getAttributes().get(CURRENT_OBSERVATION_ATTR);
        if (attr instanceof Observation observation) {
            return observation;
        }
        for (Object value : exchange.getAttributes().values()) {
            if (value instanceof Observation observation) {
                return observation;
            }
        }
        return null;
    }
}
