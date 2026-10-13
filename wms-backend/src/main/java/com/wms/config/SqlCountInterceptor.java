package com.wms.config;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.apache.ibatis.cache.CacheKey;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.plugin.*;
import org.apache.ibatis.session.ResultHandler;
import org.apache.ibatis.session.RowBounds;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * SQL 计数与慢查询观测（W4）
 *
 * <h3>为什么需要它</h3>
 * 「优化前 P95 是 X ms，优化后是 Y ms」这类数字必须能自证，面试官一定会追问
 * "你怎么测的"。而这个工具同时解决两件事：
 * <ol>
 *   <li><b>发现 N+1</b>：把一次请求执行的 SQL 条数打到日志与响应头。
 *       N+1 的典型特征就是"接口返回 1 条数据却执行了 101 条 SQL"——
 *       靠肉眼看代码容易漏，靠这个计数一目了然；</li>
 *   <li><b>量化效果</b>：优化前后跑同一个接口，对比 {@code X-Sql-Count} 与耗时，
 *       得到可复现的数字。</li>
 * </ol>
 *
 * <h3>实现方式</h3>
 * MyBatis 的 Executor#query 是**所有查询的必经之路**（selectOne/selectList/selectPage 最终都走它），
 * 在这里计数最准确，不会漏也不会重复。
 *
 * <p>计数用 {@link ThreadLocal}：一个 HTTP 请求在 Tomcat 的一个线程内完成，
 * 计数随请求开始清零、结束写响应头。**必须在 finally 里 clear**，
 * 否则线程池复用会导致下一个请求继承上一个请求的计数（这是 ThreadLocal 的经典坑）。
 *
 * <h3>开关</h3>
 * 通过 {@code wms.observability.sql-count-enabled=false} 关闭；
 * 响应头只在开启时输出，生产可按需关闭避免暴露内部信息。
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "wms.observability", name = "sql-count-enabled",
        havingValue = "true", matchIfMissing = true)
@Intercepts({
        @Signature(type = Executor.class, method = "query",
                args = {MappedStatement.class, Object.class, RowBounds.class, ResultHandler.class}),
        @Signature(type = Executor.class, method = "query",
                args = {MappedStatement.class, Object.class, RowBounds.class, ResultHandler.class,
                        CacheKey.class, BoundSql.class}),
        @Signature(type = Executor.class, method = "update",
                args = {MappedStatement.class, Object.class})
})
public class SqlCountInterceptor implements Interceptor {

    /** 当前请求已执行的 SQL 条数 */
    private static final ThreadLocal<AtomicInteger> COUNTER = ThreadLocal.withInitial(AtomicInteger::new);
    /** 当前请求内耗时最长的单条 SQL 及其耗时（用于定位慢查询） */
    private static final ThreadLocal<long[]> SLOWEST = ThreadLocal.withInitial(() -> new long[]{0, 0});

    /** 单条 SQL 超过该毫秒数就打 WARN 日志 */
    private static final long SLOW_SQL_THRESHOLD_MS = 200;

    @Override
    public Object intercept(Invocation invocation) throws Throwable {
        long start = System.currentTimeMillis();
        try {
            return invocation.proceed();
        } finally {
            long cost = System.currentTimeMillis() - start;
            COUNTER.get().incrementAndGet();

            long[] slowest = SLOWEST.get();
            if (cost > slowest[0]) {
                slowest[0] = cost;
                slowest[1] = 1;
            }
            if (cost >= SLOW_SQL_THRESHOLD_MS) {
                String statementId = "unknown";
                Object[] args = invocation.getArgs();
                if (args != null && args.length > 0 && args[0] instanceof MappedStatement ms) {
                    statementId = ms.getId();
                }
                log.warn("[sql-slow] {} 耗时 {}ms", statementId, cost);
            }
        }
    }

    @Override
    public Object plugin(Object target) {
        return Plugin.wrap(target, this);
    }

    @Override
    public void setProperties(Properties properties) {
        // 无需配置项
    }

    // ==================== 供 Filter 与本类内部使用的静态方法 ====================

    /** 当前请求已执行的 SQL 条数 */
    public static int currentCount() {
        return COUNTER.get().get();
    }

    /** 当前请求内最慢单条 SQL 的耗时（毫秒） */
    public static long slowestMs() {
        return SLOWEST.get()[0];
    }

    /** 请求开始时清零 */
    public static void reset() {
        COUNTER.get().set(0);
        SLOWEST.get()[0] = 0;
        SLOWEST.get()[1] = 0;
    }

    /** 请求结束时清理，**防止线程池复用导致计数串号** */
    public static void clear() {
        COUNTER.remove();
        SLOWEST.remove();
    }

    // ==================== 请求级过滤器：把计数写进响应头 ====================

    /**
     * 在每个请求前后重置/清理计数，并把结果写入响应头：
     * <pre>
     *   X-Sql-Count: 61        —— 本次请求执行的 SQL 条数
     *   X-Sql-Slowest-Ms: 12   —— 其中最慢的一条耗时
     * </pre>
     * 这样压测时无需看日志就能直接统计 N+1 是否消除。
     *
     * <p><b>为什么用 FilterRegistrationBean 显式注册，而不是给这个类加 @Component？</b><br>
     * 用嵌套类 + 组件扫描时，过滤器是否被容器加载依赖扫描顺序与条件注解的求值时机，
     * 实测出现过"拦截器生效但过滤器没生效"的情况（响应头一直为空）。
     * 显式注册顺序确定、条件明确，也更方便设置 order。
     */
    public static class SqlCountFilter implements Filter {

        @Override
        public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
                throws IOException, ServletException {
            reset();
            try {
                chain.doFilter(request, response);
            } finally {
                try {
                    if (response instanceof HttpServletResponse resp) {
                        // setHeader 是覆盖语义；这里包一层 try，避免响应已提交时抛异常影响主流程
                        resp.setHeader("X-Sql-Count", String.valueOf(currentCount()));
                        resp.setHeader("X-Sql-Slowest-Ms", String.valueOf(slowestMs()));
                    }
                } catch (Exception e) {
                    // 响应已提交（如流式返回）时无法再写头，属于可接受情况
                    log.debug("[sql-count] 写入响应头失败（响应可能已提交）: {}", e.getMessage());
                } finally {
                    // 必须清理：Tomcat 线程池会复用线程，不清理会导致下一个请求继承本次计数
                    clear();
                }
            }
        }
    }

    /**
     * 显式注册 SQL 计数过滤器（W4）。
     *
     * <p>order 设为 {@code Ordered.HIGHEST_PRECEDENCE + 10}：要**早于 Spring Security 的过滤器链**
     * 执行，这样响应头在所有安全过滤器之后写入，不会被覆盖或丢弃。
     */
    @Configuration
    @ConditionalOnProperty(prefix = "wms.observability", name = "sql-count-enabled",
            havingValue = "true", matchIfMissing = true)
    public static class SqlCountFilterConfig {

        @Bean
        public org.springframework.boot.web.servlet.FilterRegistrationBean<SqlCountFilter> sqlCountFilter() {
            var reg = new org.springframework.boot.web.servlet.FilterRegistrationBean<>(new SqlCountFilter());
            reg.addUrlPatterns("/api/*");
            reg.setOrder(org.springframework.core.Ordered.HIGHEST_PRECEDENCE + 10);
            reg.setName("sqlCountFilter");
            return reg;
        }
    }
}
