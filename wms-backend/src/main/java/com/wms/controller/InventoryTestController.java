package com.wms.controller;

import com.wms.common.Result;
import com.wms.service.InventoryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 库存测试接口（STEP-05 临时，验证核心方法 + 并发防超卖）
 *
 * <p>正式接口会由 STEP-06 入库单 / STEP-07 出库单 通过 Service 调用，
 * 这里只做开发期验证用。验证完可保留（对简历演示也有价值）或删除。
 */
@Slf4j
@Tag(name = "库存测试（STEP-05临时）")
@RestController
@RequestMapping("/api/test/inventory")
@RequiredArgsConstructor
public class InventoryTestController {

    private final InventoryService inventoryService;

    @Operation(summary = "入库")
    @PostMapping("/add")
    public Result<Object> add(@RequestParam Long warehouseId,
                              @RequestParam Long locationId,
                              @RequestParam Long goodsId,
                              @RequestParam int qty) {
        int after = inventoryService.add(warehouseId, locationId, goodsId, qty,
                "TEST-IN", null, "测试入库");
        return Result.success(java.util.Map.of("afterQty", after));
    }

    @Operation(summary = "出库扣减")
    @PostMapping("/deduct")
    public Result<Object> deduct(@RequestParam Long warehouseId,
                                 @RequestParam Long locationId,
                                 @RequestParam Long goodsId,
                                 @RequestParam int qty) {
        int after = inventoryService.deduct(warehouseId, locationId, goodsId, qty,
                "TEST-OUT", null, "测试出库");
        return Result.success(java.util.Map.of("afterQty", after));
    }

    @Operation(summary = "冻结")
    @PostMapping("/freeze")
    public Result<Void> freeze(@RequestParam Long warehouseId,
                               @RequestParam Long locationId,
                               @RequestParam Long goodsId,
                               @RequestParam int qty) {
        inventoryService.freeze(warehouseId, locationId, goodsId, qty,
                "TEST-FRZ", null, "测试冻结");
        return Result.success();
    }

    @Operation(summary = "解冻")
    @PostMapping("/unfreeze")
    public Result<Void> unfreeze(@RequestParam Long warehouseId,
                                 @RequestParam Long locationId,
                                 @RequestParam Long goodsId,
                                 @RequestParam int qty) {
        inventoryService.unfreeze(warehouseId, locationId, goodsId, qty,
                "TEST-UNF", null, "测试解冻");
        return Result.success();
    }

    @Operation(summary = "并发扣减测试（防超卖验证）")
    @PostMapping("/concurrent-deduct")
    public Result<Object> concurrentDeduct(@RequestParam Long warehouseId,
                                           @RequestParam Long locationId,
                                           @RequestParam Long goodsId,
                                           @RequestParam(defaultValue = "20") int threadCount,
                                           @RequestParam(defaultValue = "1") int perQty) {
        // 捕获当前请求线程的租户ID（线程池里的新线程不会自动继承 ThreadLocal）
        Long tenantId = com.wms.tenant.TenantContext.getRequiredTenantId();
        CountDownLatch ready = new CountDownLatch(threadCount);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threadCount);
        AtomicInteger ok = new AtomicInteger(0);
        AtomicInteger bad = new AtomicInteger(0);
        ExecutorService pool = Executors.newFixedThreadPool(threadCount);

        for (int i = 0; i < threadCount; i++) {
            pool.submit(() -> {
                ready.countDown();
                try {
                    start.await(); // 所有线程就绪后同时开闸
                    // 关键：新线程没有 TenantContext（ThreadLocal 不继承），手动设置租户
                    com.wms.tenant.TenantContext.setTenantId(tenantId);
                    try {
                        inventoryService.deduct(warehouseId, locationId, goodsId, perQty,
                                "CONCUR-TEST", null, "并发扣减测试");
                        ok.incrementAndGet();
                    } catch (Exception e) {
                        bad.incrementAndGet();
                    } finally {
                        com.wms.tenant.TenantContext.clear();
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }
        try {
            ready.await();
            start.countDown(); // 开闸，20 线程同时扣
            done.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        pool.shutdown();
        log.info("并发扣减结果: 成功={}, 失败={}", ok.get(), bad.get());
        return Result.success(java.util.Map.of(
                "threadCount", threadCount,
                "success", ok.get(),
                "fail", bad.get(),
                "成功线程数+失败线程数=总线程数", (ok.get() + bad.get() == threadCount)));
    }
}
