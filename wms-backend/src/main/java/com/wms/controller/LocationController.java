package com.wms.controller;

import com.wms.common.PageResult;
import com.wms.common.Result;
import com.wms.dto.LocationSaveReq;
import com.wms.dto.PageQuery;
import com.wms.entity.Location;
import com.wms.service.LocationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * 库位管理接口
 *
 * <p>库位挂在仓库下，支持按 warehouseId 过滤。
 */
@Tag(name = "库位管理")
@RestController
@RequestMapping("/api/location")
@RequiredArgsConstructor
public class LocationController {

    private final LocationService locationService;

    @Operation(summary = "新增库位")
    @PostMapping
    public Result<Long> create(@Valid @RequestBody LocationSaveReq req) {
        return Result.success(locationService.create(req));
    }

    @Operation(summary = "更新库位")
    @PutMapping
    public Result<Void> update(@Valid @RequestBody LocationSaveReq req) {
        locationService.update(req);
        return Result.success();
    }

    @Operation(summary = "删除库位")
    @DeleteMapping("/{id:\\d+}")
    public Result<Void> delete(@PathVariable Long id) {
        locationService.delete(id);
        return Result.success();
    }

    @Operation(summary = "分页查询库位")
    @GetMapping("/page")
    public Result<PageResult<Location>> page(PageQuery query,
                                             @RequestParam(required = false) Long warehouseId) {
        return Result.success(locationService.page(
                query.getPageNum(), query.getPageSize(), query.getKeyword(), warehouseId));
    }

    @Operation(summary = "库位详情")
    @GetMapping("/{id:\\d+}")
    public Result<Location> get(@PathVariable Long id) {
        return Result.success(locationService.getById(id));
    }
}
