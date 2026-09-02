package com.wms.controller;

import com.wms.common.PageResult;
import com.wms.common.Result;
import com.wms.dto.StocktakingCreateReq;
import com.wms.dto.StocktakingRealQtyReq;
import com.wms.entity.Stocktaking;
import com.wms.service.StocktakingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 盘点单管理接口
 *
 * <p>接口设计对应 F13 盘点流程：
 * <pre>
 *   POST /api/stocktaking             创建草稿
 *   POST /api/stocktaking/{id}/start  发起盘点（生成明细+锁定账面数）
 *   POST /api/stocktaking/{id}/real   录入实盘（可多次）
 *   POST /api/stocktaking/{id}/finish 完成录入（待确认）
 *   POST /api/stocktaking/{id}/confirm 确认盘点（按实盘修正库存+差异流水）
 *   GET  /api/stocktaking/page        分页
 *   GET  /api/stocktaking/{id}        详情（主单+明细）
 * </pre>
 */
@Tag(name = "盘点单管理")
@RestController
@RequestMapping("/api/stocktaking")
@RequiredArgsConstructor
@com.wms.annotation.RequirePackage(com.wms.common.PermissionCodes.STOCKTAKING) // D-003: 仅高级版可用
public class StocktakingController {

    private final StocktakingService stocktakingService;

    @Operation(summary = "创建盘点单草稿")
    @PostMapping
    public Result<Long> create(@Valid @RequestBody StocktakingCreateReq req,
                               @RequestAttribute("userId") Long userId) {
        return Result.success(stocktakingService.create(req, userId));
    }

    @Operation(summary = "发起盘点（生成明细+锁定账面数）")
    @PostMapping("/{id}/start")
    public Result<Void> start(@PathVariable Long id,
                              @RequestAttribute("userId") Long userId) {
        stocktakingService.start(id, userId);
        return Result.success();
    }

    @Operation(summary = "录入实盘数量")
    @PostMapping("/{id}/real")
    public Result<Void> enterRealQty(@PathVariable Long id,
                                     @Valid @RequestBody StocktakingRealQtyReq req,
                                     @RequestAttribute("userId") Long userId) {
        stocktakingService.enterRealQty(id, req, userId);
        return Result.success();
    }

    @Operation(summary = "完成实盘录入（进入待确认）")
    @PostMapping("/{id}/finish")
    public Result<Void> finishEntry(@PathVariable Long id,
                                    @RequestAttribute("userId") Long userId) {
        stocktakingService.finishEntry(id, userId);
        return Result.success();
    }

    @Operation(summary = "确认盘点（按实盘修正库存+差异流水）")
    @PostMapping("/{id}/confirm")
    public Result<Integer> confirm(@PathVariable Long id,
                                   @RequestAttribute("userId") Long userId) {
        return Result.success(stocktakingService.confirm(id, userId));
    }

    @Operation(summary = "分页查询盘点单")
    @GetMapping("/page")
    public Result<PageResult<Stocktaking>> page(@RequestParam(defaultValue = "1") Integer pageNum,
                                                @RequestParam(defaultValue = "10") Integer pageSize,
                                                @RequestParam(required = false) String takeNo,
                                                @RequestParam(required = false) Integer status) {
        return Result.success(stocktakingService.page(pageNum, pageSize, takeNo, status));
    }

    @Operation(summary = "盘点单详情（主单+明细）")
    @GetMapping("/{id:\\d+}")
    public Result<Map<String, Object>> detail(@PathVariable Long id) {
        return Result.success(stocktakingService.detail(id));
    }
}
