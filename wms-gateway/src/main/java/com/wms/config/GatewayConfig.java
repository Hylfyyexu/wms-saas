package com.wms.config;

import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import reactor.core.publisher.Mono;

/**
 * 网关限流 KeyResolver（STEP-33）
 *
 * <p>{@link KeyResolver} 决定「按什么维度限流」。这里按<strong>客户端 IP</strong> 限流，
 * 即同一 IP 在窗口内的请求数受令牌桶约束；超出 {@code burstCapacity} 返回 429。
 *
 * <p>多实例下网关共享同一个 Redis 令牌桶，所以限流是集群级（不是每实例各限一次），
 * 配合 {@code spring.redis} 即可横向扩展。
 */
@Configuration
public class GatewayConfig {

    @Bean
    public KeyResolver ipKeyResolver() {
        return exchange -> Mono.just(
                exchange.getRequest().getRemoteAddress().getAddress().getHostAddress());
    }
}
