package com.wms.controller;

import com.wms.common.PageResult;
import com.wms.common.Result;
import com.wms.dto.GoodsSaveReq;
import com.wms.dto.PageQuery;
import com.wms.entity.Goods;
import com.wms.service.GoodsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * 商品 SKU 管理接口
 */
@Tag(name = "商品SKU管理")
@RestController
@RequestMapping("/api/goods")
@RequiredArgsConstructor
public class GoodsController {

    private final GoodsService goodsService;

    @Operation(summary = "新增SKU")
    @PostMapping
    public Result<Long> create(@Valid @RequestBody GoodsSaveReq req) {
        return Result.success(goodsService.create(req));
    }

    @Operation(summary = "更新SKU")
    @PutMapping
    public Result<Void> update(@Valid @RequestBody GoodsSaveReq req) {
        goodsService.update(req);
        return Result.success();
    }

    @Operation(summary = "删除SKU")
    @DeleteMapping("/{id:\\d+}")
    public Result<Void> delete(@PathVariable Long id) {
        goodsService.delete(id);
        return Result.success();
    }

    @Operation(summary = "分页查询SKU")
    @GetMapping("/page")
    public Result<PageResult<Goods>> page(PageQuery query) {
        return Result.success(goodsService.page(
                query.getPageNum(), query.getPageSize(), query.getKeyword()));
    }

    @Operation(summary = "SKU详情")
    @GetMapping("/{id:\\d+}")
    public Result<Goods> get(@PathVariable Long id) {
        return Result.success(goodsService.getById(id));
    }
}
