package com.wms.controller;

import com.wms.common.PageResult;
import com.wms.common.Result;
import com.wms.dto.OrderImportReq;
import com.wms.entity.WmsOrder;
import com.wms.service.WmsOrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 电商订单管理接口（F14 订单导入）
 *
 * <pre>
 *   POST /api/order/import  导入电商订单（防重复）
 *   GET  /api/order/page    分页查询
 *   GET  /api/order/{id}    详情（主单+明细）
 * </pre>
 */
@Tag(name = "电商订单管理")
@RestController
@RequestMapping("/api/order")
@RequiredArgsConstructor
public class WmsOrderController {

    private final WmsOrderService wmsOrderService;

    @Operation(summary = "导入电商订单（订单号全局唯一防重复）")
    @PostMapping("/import")
    public Result<Long> importOrder(@Valid @RequestBody OrderImportReq req) {
        return Result.success(wmsOrderService.importOrder(req));
    }

    @Operation(summary = "分页查询订单")
    @GetMapping("/page")
    public Result<PageResult<WmsOrder>> page(@RequestParam(defaultValue = "1") Integer pageNum,
                                             @RequestParam(defaultValue = "10") Integer pageSize,
                                             @RequestParam(required = false) String orderNo,
                                             @RequestParam(required = false) String platform,
                                             @RequestParam(required = false) Integer status) {
        return Result.success(wmsOrderService.page(pageNum, pageSize, orderNo, platform, status));
    }

    @Operation(summary = "订单详情（主单+明细）")
    @GetMapping("/{id:\\d+}")
    public Result<Map<String, Object>> detail(@PathVariable Long id) {
        return Result.success(wmsOrderService.detail(id));
    }
}
