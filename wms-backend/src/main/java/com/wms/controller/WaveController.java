package com.wms.controller;

import com.wms.common.Result;
import com.wms.service.PickingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 波次拣货接口（二期 STEP-15）
 *
 * <pre>
 *   POST /api/picking/wave/create       聚合同一仓库的多个待拣货单为波次，返回波次号 + 路径
 *   GET  /api/picking/wave/{batchNo}/path  查询波次建议拣货路径（按库位坐标最近邻贪心排序）
 * </pre>
 *
 * <p>波次模型复用 D-010 预留的 {@code picking.batch_no} 字段，不新增波次表。
 */
@Tag(name = "波次拣货")
@RestController
@RequestMapping("/api/picking/wave")
@RequiredArgsConstructor
public class WaveController {

    private final PickingService pickingService;

    @Operation(summary = "创建波次（聚合多个待拣货单）")
    @PostMapping("/create")
    public Result<Map<String, Object>> create(@RequestParam Long warehouseId,
                                              @RequestBody List<Long> pickingIds,
                                              @RequestAttribute("userId") Long userId) {
        return Result.success(pickingService.createWave(warehouseId, pickingIds, userId));
    }

    @Operation(summary = "波次路径规划（按库位坐标贪心排序）")
    @GetMapping("/{batchNo}/path")
    public Result<List<Map<String, Object>>> path(@PathVariable String batchNo) {
        return Result.success(pickingService.wavePath(batchNo));
    }
}
