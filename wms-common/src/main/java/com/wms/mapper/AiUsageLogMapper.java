package com.wms.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.wms.entity.AiUsageLog;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

/**
 * AI 用量记录 Mapper（W2）
 */
@Mapper
public interface AiUsageLogMapper extends BaseMapper<AiUsageLog> {

    /**
     * 按租户统计本月用量（成本报表 / 配额对账用）。
     *
     * <p>用 SQL 聚合而不是把明细捞进内存 —— 用量表增长最快，
     * 报表必须走聚合查询。
     */
    @Select("""
            SELECT COUNT(*)                                   AS calls,
                   COALESCE(SUM(total_tokens), 0)             AS totalTokens,
                   COALESCE(SUM(prompt_tokens), 0)            AS promptTokens,
                   COALESCE(SUM(completion_tokens), 0)        AS completionTokens,
                   COALESCE(SUM(cost), 0)                     AS totalCost
            FROM ai_usage_log
            WHERE tenant_id = #{tenantId}
              AND create_time >= #{monthStart}
            """)
    Map<String, Object> sumMonthly(@Param("tenantId") Long tenantId,
                                   @Param("monthStart") java.time.LocalDateTime monthStart);

    /**
     * 按天统计最近 N 天的用量趋势（成本趋势图用）。
     */
    @Select("""
            SELECT DATE(create_time)                AS day,
                   COUNT(*)                         AS calls,
                   COALESCE(SUM(total_tokens), 0)   AS totalTokens,
                   COALESCE(SUM(cost), 0)           AS totalCost
            FROM ai_usage_log
            WHERE tenant_id = #{tenantId}
              AND create_time >= #{from}
            GROUP BY DATE(create_time)
            ORDER BY day
            """)
    List<Map<String, Object>> dailyTrend(@Param("tenantId") Long tenantId,
                                         @Param("from") java.time.LocalDateTime from);

    /**
     * 全平台按租户汇总用量（运营侧看谁在用、谁在烧钱）。
     */
    @Select("""
            SELECT tenant_id                        AS tenantId,
                   COUNT(*)                         AS calls,
                   COALESCE(SUM(total_tokens), 0)   AS totalTokens,
                   COALESCE(SUM(cost), 0)           AS totalCost
            FROM ai_usage_log
            WHERE create_time >= #{from}
            GROUP BY tenant_id
            ORDER BY totalCost DESC
            """)
    List<Map<String, Object>> sumByTenant(@Param("from") java.time.LocalDateTime from);
}
