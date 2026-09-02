package com.wms.controller;

import com.wms.common.Result;
import com.wms.service.StatisticsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * BI 统计分析接口（二期 STEP-18 大屏）
 *
 * <pre>
 *   GET /api/statistics/overview        总览 KPI（仓库数/在库量/可用量/冻结量/待拣货/低库存数）
 *   GET /api/statistics/in-out-trend    出入库量趋势（按天，?days=30）
 *   GET /api/statistics/warehouse-stock  各仓库库存分布
 *   GET /api/statistics/slow-moving      滞销 TOP（?topN=10）
 *   GET /api/statistics/moving-rate      动销率（?days=30）
 *   GET /api/statistics/low-stock        低库存预警清单
 * </pre>
 *
 * <p>所有查询走 MyBatis-Plus 拦截器自动带 tenant_id，本控制器不做任何租户参数透传。
 */
@Tag(name = "BI 统计分析")
@RestController
@RequestMapping("/api/statistics")
@RequiredArgsConstructor
public class StatisticsController {

    private final StatisticsService statisticsService;

    @Operation(summary = "大屏总览 KPI")
    @GetMapping("/overview")
    public Result<Map<String, Object>> overview() {
        return Result.success(statisticsService.overview());
    }

    @Operation(summary = "出入库量趋势（按天）")
    @GetMapping("/in-out-trend")
    public Result<List<Map<String, Object>>> inOutTrend(@RequestParam(defaultValue = "30") int days) {
        return Result.success(statisticsService.inOutTrend(days));
    }

    @Operation(summary = "各仓库库存分布")
    @GetMapping("/warehouse-stock")
    public Result<List<Map<String, Object>>> warehouseStock() {
        return Result.success(statisticsService.warehouseStock());
    }

    @Operation(summary = "滞销 TOP")
    @GetMapping("/slow-moving")
    public Result<List<Map<String, Object>>> slowMoving(@RequestParam(defaultValue = "10") int topN) {
        return Result.success(statisticsService.slowMoving(topN));
    }

    @Operation(summary = "动销率")
    @GetMapping("/moving-rate")
    public Result<Map<String, Object>> movingRate(@RequestParam(defaultValue = "30") int days) {
        return Result.success(statisticsService.movingRate(days));
    }

    @Operation(summary = "低库存预警清单")
    @GetMapping("/low-stock")
    public Result<List<Map<String, Object>>> lowStock() {
        return Result.success(statisticsService.lowStock());
    }
}
