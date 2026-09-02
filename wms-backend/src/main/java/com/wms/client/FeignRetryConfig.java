package com.wms.client;

import feign.Retryer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Feign 重试配置（STEP-38）——注册只重试幂等方法的 Retryer。
 *
 * <p><b>它凭什么能生效？</b><br>
 * Spring Cloud OpenFeign 的 {@code FeignClientsConfiguration} 里默认注册了
 * {@code Retryer.NEVER_RETRY}（即<b>从不重试</b>），标注为 {@code @ConditionalOnMissingBean}。
 * 所以这里只要提供一个自己的 {@code Retryer} bean，默认值自动退位 —— 无需任何额外开关。
 *
 * <p><b>作用域注意：</b>这个 bean 是<b>全局</b>的，对当前服务所有 Feign Client 生效
 * （目前只有 {@link GoodsClient}）。如果将来某个 Feign Client 需要不同策略，
 * 要用 {@code @FeignClient(configuration = XxxConfig.class)} 单独覆盖，
 * 别改这个全局 bean，否则会波及其他调用方。
 *
 * <p><b>为什么参数走配置而不是硬编码？</b><br>
 * 重试次数与退避时间属于<b>运维调参</b>范畴：压测时想放大、生产环境想收紧，
 * 都不应该改代码重新发版。默认值写在 {@code @Value} 里，不配也能跑。
 */
@Configuration
public class FeignRetryConfig {

    @Bean
    public Retryer feignRetryer(
            @Value("${wms.feign.retry.max-attempts:3}") int maxAttempts,
            @Value("${wms.feign.retry.backoff-millis:100}") long backoffMillis,
            @Value("${wms.feign.retry.max-backoff-millis:1000}") long maxBackoffMillis) {
        return new IdempotentGetRetryer(maxAttempts, backoffMillis, maxBackoffMillis);
    }
}
