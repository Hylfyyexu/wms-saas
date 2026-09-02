package com.wms.controller;

import com.wms.common.PageResult;
import com.wms.common.Result;
import com.wms.service.InventoryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 库存查询控制器（D-001 只读查询，不改库存）。
 * 所有接口要求登录，租户隔离由拦截器自动完成。
 */
@Tag(name = "库存查询")
@RestController
@RequestMapping("/api/inventory")
@RequiredArgsConstructor
public class InventoryController {

    private final InventoryService inventoryService;

    @Operation(summary = "库存分页查询")
    @GetMapping("/page")
    public Result<PageResult<Map<String, Object>>> page(
            @RequestParam(defaultValue = "1") Integer pageNum,
            @RequestParam(defaultValue = "10") Integer pageSize,
            @RequestParam(required = false) Long warehouseId,
            @RequestParam(required = false) Long goodsId,
            @RequestParam(required = false) Integer lowStock) {
        return Result.success(inventoryService.page(pageNum, pageSize, warehouseId, goodsId, lowStock));
    }
}
