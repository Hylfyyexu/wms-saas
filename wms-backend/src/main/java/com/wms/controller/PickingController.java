package com.wms.controller;

import com.wms.common.PageResult;
import com.wms.common.Result;
import com.wms.entity.Picking;
import com.wms.service.PickingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 拣货单管理接口（F15 拣货 + D-002 自动生成出库单）
 *
 * <pre>
 *   POST /api/picking/order/{orderId}   为订单生成拣货单（freeze冻结）
 *   POST /api/picking/{id}/start        开始拣货
 *   POST /api/picking/{id}/complete     完成拣货（unfreeze解冻+自动生成出库单草稿）
 *   GET  /api/picking/page              分页
 *   GET  /api/picking/{id}              详情
 * </pre>
 */
@Tag(name = "拣货单管理")
@RestController
@RequestMapping("/api/picking")
@RequiredArgsConstructor
public class PickingController {

    private final PickingService pickingService;

    @Operation(summary = "为订单生成拣货单（冻结库存）")
    @PostMapping("/order/{orderId}")
    public Result<Long> createForOrder(@PathVariable Long orderId,
                                       @RequestAttribute("userId") Long userId) {
        return Result.success(pickingService.createPickingForOrder(orderId, userId));
    }

    @Operation(summary = "开始拣货")
    @PostMapping("/{id}/start")
    public Result<Void> start(@PathVariable Long id,
                              @RequestAttribute("userId") Long userId) {
        pickingService.start(id, userId);
        return Result.success();
    }

    @Operation(summary = "完成拣货（解冻+自动生成出库单草稿）")
    @PostMapping("/{id}/complete")
    public Result<Integer> complete(@PathVariable Long id,
                                    @RequestAttribute("userId") Long userId) {
        return Result.success(pickingService.complete(id, userId));
    }

    @Operation(summary = "分页查询拣货单")
    @GetMapping("/page")
    public Result<PageResult<Picking>> page(@RequestParam(defaultValue = "1") Integer pageNum,
                                            @RequestParam(defaultValue = "10") Integer pageSize,
                                            @RequestParam(required = false) String pickNo,
                                            @RequestParam(required = false) Integer status) {
        return Result.success(pickingService.page(pageNum, pageSize, pickNo, status));
    }

    @Operation(summary = "拣货单详情（主单+明细）")
    @GetMapping("/{id:\\d+}")
    public Result<Map<String, Object>> detail(@PathVariable Long id) {
        return Result.success(pickingService.detail(id));
    }
}
