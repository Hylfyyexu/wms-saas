package com.wms.controller;

import com.wms.common.PageResult;
import com.wms.common.Result;
import com.wms.dto.StockInAuditReq;
import com.wms.dto.StockInSaveReq;
import com.wms.entity.StockIn;
import com.wms.service.StockInService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 入库单管理接口
 *
 * <p>接口设计对应 F11 状态机的每一步操作：
 * <pre>
 *   POST /api/stock-in             创建草稿
 *   POST /api/stock-in/{id}/submit 提交（草稿->待审核）
 *   POST /api/stock-in/audit       审核（通过/驳回）
 *   POST /api/stock-in/{id}/execute 执行入库（已审核->已完成）
 *   GET  /api/stock-in/page        分页查询
 *   GET  /api/stock-in/{id}        详情（主单+明细）
 * </pre>
 *
 * <p>当前登录用户 ID 从 JwtFilter 写入的 request attribute "userId" 取，
 * 用于记录创建人/审核人/入库操作人，不污染业务参数。
 */
@Tag(name = "入库单管理")
@RestController
@RequestMapping("/api/stock-in")
@RequiredArgsConstructor
public class StockInController {

    private final StockInService stockInService;

    @Operation(summary = "创建入库单草稿")
    @PostMapping
    public Result<Long> create(@Valid @RequestBody StockInSaveReq req,
                               @RequestAttribute("userId") Long userId) {
        return Result.success(stockInService.create(req, userId));
    }

    @Operation(summary = "提交入库单（草稿->待审核）")
    @PostMapping("/{id}/submit")
    public Result<Void> submit(@PathVariable Long id,
                               @RequestAttribute("userId") Long userId) {
        stockInService.submit(id, userId);
        return Result.success();
    }

    @Operation(summary = "审核入库单（通过/驳回）")
    @PostMapping("/audit")
    public Result<Void> audit(@Valid @RequestBody StockInAuditReq req,
                              @RequestAttribute("userId") Long userId) {
        stockInService.audit(req, userId);
        return Result.success();
    }

    @Operation(summary = "执行入库（已审核->已完成，库存增加+流水）")
    @PostMapping("/{id}/execute")
    public Result<Integer> execute(@PathVariable Long id,
                                   @RequestAttribute("userId") Long userId) {
        return Result.success(stockInService.execute(id, userId));
    }

    @Operation(summary = "分页查询入库单")
    @GetMapping("/page")
    public Result<PageResult<StockIn>> page(@RequestParam(defaultValue = "1") Integer pageNum,
                                            @RequestParam(defaultValue = "10") Integer pageSize,
                                            @RequestParam(required = false) String inNo,
                                            @RequestParam(required = false) String source,
                                            @RequestParam(required = false) Integer status) {
        return Result.success(stockInService.page(pageNum, pageSize, inNo, source, status));
    }

    @Operation(summary = "入库单详情（主单+明细）")
    @GetMapping("/{id:\\d+}")
    public Result<Map<String, Object>> detail(@PathVariable Long id) {
        return Result.success(stockInService.detail(id));
    }
}
