package com.wms.tenant;

import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.TenantLineInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.handler.TenantLineHandler;
import net.sf.jsqlparser.expression.Expression;
import net.sf.jsqlparser.expression.LongValue;
import net.sf.jsqlparser.expression.NullValue;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Mybatis-Plus 拦截器配置
 *
 * <p>这里是<b>多租户数据隔离的技术核心</b>。配置了两种拦截器：
 * <ol>
 *   <li><b>TenantLineInnerInterceptor（多租户拦截器）</b>：拦截所有 Mapper 的 SELECT/INSERT/UPDATE/DELETE，
 *       自动拼上租户条件。这是全项目隔离的自动兜底层。</li>
 *   <li><b>PaginationInnerInterceptor（分页拦截器）</b>：让 Mybatis-Plus 的 Page 分页生效。</li>
 * </ol>
 *
 * <p><b>TenantLineHandler 里两个关键方法的含义：</b>
 * <ul>
 *   <li>{@code getTenantId()}：返回当前租户 ID。Mybatis-Plus 用返回值拼到 SQL 里。
 *       <b>必须从 TenantContext 取</b>（ThreadLocal），否则无法自动匹配当前登录租户。
 *       注意：这里不能用 getRequiredTenantId() 抛异常，因为平台管理员（tenantId=null）
 *       查平台表时不能抛——所以用 getTenantId()（允许 null）。</li>
 *   <li>{@code ignoreTable()}：返回 true 的表<b>不参与</b>租户过滤（白名单）。
 *       平台表（租户表、用户表、角色表、套餐表）在这里忽略。
 *       <b>D-004 关键：sys_user 在白名单里</b>，所以租户管理员查账号时，
 *       Service 层必须手动拼 tenant_id，见 UserService。</li>
 * </ul>
 *
 * <p><b>为什么 SELECT 用 NullValue() 而不是直接不拼？</b><br>
 * 当 getTenantId() 返回 null（平台账号访问业务表）时，Mybatis-Plus 拼出的条件是
 * {@code tenant_id = NULL}，这永远不成立 → 查不到任何业务数据 → 相当于天然拒绝，
 * 而不是把全库查出来。这是很巧妙的一层保护。
 */
@Configuration
public class MybatisPlusConfig {

    /** 租户过滤白名单表：这些表不自动拼 tenant_id（平台级表） */
    private static final Set<String> IGNORE_TABLES = new HashSet<>(Arrays.asList(
            "tenant",          // 租户表本身，平台管
            "tenant_package",  // 套餐表，平台定
            "sys_user",        // 用户表（D-004：白名单，租户侧手动拼）
            "sys_role"         // 角色表，平台定
    ));

    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();

        // 1. 多租户拦截器
        TenantLineInnerInterceptor tenantInterceptor = new TenantLineInnerInterceptor();
        tenantInterceptor.setTenantLineHandler(new TenantLineHandler() {
            @Override
            public Expression getTenantId() {
                Long tenantId = TenantContext.getTenantId();
                // 平台管理员（null）查业务表时，拼 tenant_id = NULL（永不成立），天然拦截
                if (tenantId == null) {
                    return new NullValue();
                }
                return new LongValue(tenantId);
            }

            @Override
            public String getTenantIdColumn() {
                return "tenant_id";
            }

            @Override
            public boolean ignoreTable(String tableName) {
                // 白名单表跳过租户过滤
                return IGNORE_TABLES.contains(tableName.toLowerCase());
            }
        });
        interceptor.addInnerInterceptor(tenantInterceptor);

        // 2. 分页拦截器
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor());

        return interceptor;
    }
}
