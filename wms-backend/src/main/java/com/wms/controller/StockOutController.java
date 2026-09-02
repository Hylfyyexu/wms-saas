package com.wms.controller;

import com.wms.common.PageResult;
import com.wms.common.Result;
import com.wms.dto.StockOutAuditReq;
import com.wms.dto.StockOutSaveReq;
import com.wms.entity.StockOut;
import com.wms.service.StockOutService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 出库单管理接口（库存扣减唯一入口）
 *
 * <p>接口设计与入库单对称：
 * <pre>
 *   POST /api/stock-out             创建草稿
 *   POST /api/stock-out/{id}/submit 提交
 *   POST /api/stock-out/audit       审核（通过/驳回）
 *   POST /api/stock-out/{id}/execute 执行出库（唯一扣减库存）
 *   GET  /api/stock-out/page        分页
 *   GET  /api/stock-out/{id}        详情
 * </pre>
 */
@Tag(name = "出库单管理")
@RestController
@RequestMapping("/api/stock-out")
@RequiredArgsConstructor
public class StockOutController {

    private final StockOutService stockOutService;

    @Operation(summary = "创建出库单草稿")
    @PostMapping
    public Result<Long> create(@Valid @RequestBody StockOutSaveReq req,
                               @RequestAttribute("userId") Long userId) {
        return Result.success(stockOutService.create(req, userId));
    }

    @Operation(summary = "提交出库单（草稿->待审核）")
    @PostMapping("/{id}/submit")
    public Result<Void> submit(@PathVariable Long id,
                               @RequestAttribute("userId") Long userId) {
        stockOutService.submit(id, userId);
        return Result.success();
    }

    @Operation(summary = "审核出库单（通过/驳回）")
    @PostMapping("/audit")
    public Result<Void> audit(@Valid @RequestBody StockOutAuditReq req,
                              @RequestAttribute("userId") Long userId) {
        stockOutService.audit(req, userId);
        return Result.success();
    }

    @Operation(summary = "执行出库（唯一扣减库存+流水，库存不足整单拦截）")
    @PostMapping("/{id}/execute")
    public Result<Integer> execute(@PathVariable Long id,
                                   @RequestAttribute("userId") Long userId) {
        return Result.success(stockOutService.execute(id, userId));
    }

    @Operation(summary = "分页查询出库单")
    @GetMapping("/page")
    public Result<PageResult<StockOut>> page(@RequestParam(defaultValue = "1") Integer pageNum,
                                             @RequestParam(defaultValue = "10") Integer pageSize,
                                             @RequestParam(required = false) String outNo,
                                             @RequestParam(required = false) String type,
                                             @RequestParam(required = false) Integer status) {
        return Result.success(stockOutService.page(pageNum, pageSize, outNo, type, status));
    }

    @Operation(summary = "出库单详情（主单+明细）")
    @GetMapping("/{id:\\d+}")
    public Result<Map<String, Object>> detail(@PathVariable Long id) {
        return Result.success(stockOutService.detail(id));
    }
}
