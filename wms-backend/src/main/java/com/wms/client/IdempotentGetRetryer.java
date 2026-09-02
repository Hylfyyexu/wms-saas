package com.wms.client;

import feign.RetryableException;
import feign.Retryer;
import lombok.extern.slf4j.Slf4j;

/**
 * Feign 重试器（STEP-38）——只对【幂等的安全方法】重试，带指数退避。
 *
 * <p><b>为什么必须自己做，而不是直接用 {@code Retryer.Default}？</b><br>
 * Feign 内置的 {@code Retryer.Default} 不区分 HTTP 方法，对 POST 也重试。
 * 在本项目里这是灾难性的：订单导入是 POST，重试可能造成<b>重复下单</b>；
 * 库存扣减重试可能造成<b>重复扣减</b>。所以必须按方法类型严格过滤。
 *
 * <p><b>为什么只放行 GET / HEAD / OPTIONS / TRACE？</b><br>
 * 这四个是 HTTP 规范定义的<b>安全方法</b>（不产生副作用），可以放心重试。
 * PUT / DELETE 虽然在 REST 语义上是幂等的，但幂等性<b>依赖服务端实现</b>——
 * 服务端若没做幂等（比如 DELETE 返回 404 而非 200），重试就会出问题。
 * 保守起见只放行真正无副作用的方法，宁可少重试，不可错重试。
 *
 * <p><b>与 Resilience4j 熔断的分工：</b>
 * <ul>
 *   <li><b>重试（本类）</b>：应对<u>瞬时</u>故障（网络闪断、下游重启中、GC 停顿），
 *       在单次调用内部消化，成功后业务无感知。</li>
 *   <li><b>熔断（STEP-32）</b>：应对<u>持续</u>故障，连续失败后快速失败，防止雪崩。</li>
 * </ul>
 * 重试发生在熔断器<u>内部</u>——即重试全部失败后，才计为熔断器的 1 次失败。
 * 这样分工清晰：抖动由重试消化，真宕机由熔断兜底。
 *
 * <p><b>退避策略：</b>指数退避 {@code backoff * 2^(n-1)}，上限 {@code maxBackoff}，
 * 避免重试风暴把刚要恢复的下游再次打垮。
 */
@Slf4j
public class IdempotentGetRetryer implements Retryer {

    /** 总尝试次数（含首次），默认 3 = 首次 1 次 + 重试 2 次 */
    private final int maxAttempts;
    /** 首次退避基数（毫秒） */
    private final long backoffMillis;
    /** 退避上限（毫秒），防止指数增长失控 */
    private final long maxBackoffMillis;
    /** 当前是第几次尝试，从 1 开始 */
    private int attempt;

    public IdempotentGetRetryer(int maxAttempts, long backoffMillis, long maxBackoffMillis) {
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts 必须 >= 1");
        }
        this.maxAttempts = maxAttempts;
        this.backoffMillis = backoffMillis;
        this.maxBackoffMillis = maxBackoffMillis;
        this.attempt = 1;
    }

    @Override
    public void continueOrPropagate(RetryableException e) {
        feign.Request.HttpMethod method = e.request().httpMethod();

        // 非安全方法一律不重试：宁可快速失败让上层处理，也不能冒险产生重复副作用
        if (!isSafeMethod(method)) {
            log.warn("[FEIGN-RETRY] 跳过重试：{} 是非幂等方法，重试可能造成重复副作用 -> {}",
                    method, e.getMessage());
            throw e;
        }

        if (attempt >= maxAttempts) {
            log.warn("[FEIGN-RETRY] 重试耗尽：{} 已尝试 {}/{} 次，放弃 -> {}",
                    e.request().url(), attempt, maxAttempts, e.getMessage());
            throw e;
        }

        long interval = nextBackoffMillis();
        log.warn("[FEIGN-RETRY] {} {} 失败，{}/{} 次尝试，{}ms 后重试 -> {}",
                method, e.request().url(), attempt, maxAttempts, interval, e.getMessage());
        attempt++;

        try {
            Thread.sleep(interval);
        } catch (InterruptedException ie) {
            // 恢复中断标记，让上层能感知，别吞掉
            Thread.currentThread().interrupt();
            throw e;
        }
    }

    /**
     * HTTP 安全方法：GET / HEAD / OPTIONS / TRACE 不产生副作用，可安全重试。
     * POST / PUT / DELETE / PATCH 一律不重试（PUT/DELETE 的幂等性依赖服务端实现，不能假设）。
     */
    private boolean isSafeMethod(feign.Request.HttpMethod method) {
        return method == feign.Request.HttpMethod.GET
                || method == feign.Request.HttpMethod.HEAD
                || method == feign.Request.HttpMethod.OPTIONS
                || method == feign.Request.HttpMethod.TRACE;
    }

    /** 指数退避：backoff * 2^(attempt-1)，不超过 maxBackoff */
    private long nextBackoffMillis() {
        long interval = (long) (backoffMillis * Math.pow(2, attempt - 1));
        return Math.min(interval, maxBackoffMillis);
    }

    /**
     * Feign 每次调用前会 clone 一个重试器（保证各请求的 attempt 计数互不干扰），
     * 所以这里必须返回一个<b>全新实例</b>；返回 this 会导致计数串味。
     */
    @Override
    public Retryer clone() {
        return new IdempotentGetRetryer(maxAttempts, backoffMillis, maxBackoffMillis);
    }
}
