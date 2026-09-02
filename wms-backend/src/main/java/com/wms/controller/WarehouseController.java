package com.wms.controller;

import com.wms.common.PageResult;
import com.wms.common.Result;
import com.wms.dto.PageQuery;
import com.wms.dto.WarehouseSaveReq;
import com.wms.entity.Warehouse;
import com.wms.service.WarehouseService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * 仓库管理接口
 *
 * <p>所有接口都要求登录（SecurityConfig 已配置 anyRequest.authenticated()），
 * 且仓库是业务表，租户隔离由拦截器自动处理。
 */
@Tag(name = "仓库管理")
@RestController
@RequestMapping("/api/warehouse")
@RequiredArgsConstructor
public class WarehouseController {

    private final WarehouseService warehouseService;

    @Operation(summary = "新增仓库")
    @PostMapping
    public Result<Long> create(@Valid @RequestBody WarehouseSaveReq req) {
        return Result.success(warehouseService.create(req));
    }

    @Operation(summary = "更新仓库")
    @PutMapping
    public Result<Void> update(@Valid @RequestBody WarehouseSaveReq req) {
        warehouseService.update(req);
        return Result.success();
    }

    @Operation(summary = "删除仓库")
    @DeleteMapping("/{id:\\d+}")
    public Result<Void> delete(@PathVariable Long id) {
        warehouseService.delete(id);
        return Result.success();
    }

    @Operation(summary = "分页查询仓库")
    @GetMapping("/page")
    public Result<PageResult<Warehouse>> page(PageQuery query) {
        return Result.success(warehouseService.page(
                query.getPageNum(), query.getPageSize(), query.getKeyword()));
    }

    @Operation(summary = "仓库详情")
    @GetMapping("/{id:\\d+}")
    public Result<Warehouse> get(@PathVariable Long id) {
        return Result.success(warehouseService.getById(id));
    }
}
