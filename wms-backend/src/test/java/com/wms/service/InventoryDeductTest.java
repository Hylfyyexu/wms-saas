package com.wms.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.wms.common.BizException;
import com.wms.entity.Inventory;
import com.wms.entity.InventoryLog;
import com.wms.mapper.GoodsMapper;
import com.wms.mapper.InventoryLogMapper;
import com.wms.mapper.InventoryMapper;
import com.wms.mapper.LocationMapper;
import com.wms.mapper.WarehouseMapper;
import com.wms.tenant.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/**
 * 库存扣减测试（W3）
 *
 * <p>锁定三件事：
 * <ol>
 *   <li><b>方案 B 能区分失败原因</b>：库存不足 vs 并发冲突，提示语不同 —— 这是 W3 的核心；
 *   <li><b>跨库位拆分</b>：总库存够时不应该因为"单个库位不够"而失败（原实现的真实缺陷）；
 *   <li>扣减失败必须抛异常，让 @Transactional 回滚整单，不能留下"扣了一半"的脏数据。
 * </ol>
 */
class InventoryDeductTest {

    private InventoryMapper inventoryMapper;
    private InventoryLogMapper inventoryLogMapper;
    private InventoryService service;

    private Inventory inventory(Long id, Long locationId, int qty, int frozen, int version) {
        Inventory inv = new Inventory();
        inv.setId(id);
        inv.setTenantId(1001L);
        inv.setWarehouseId(1L);
        inv.setLocationId(locationId);
        inv.setGoodsId(9L);
        inv.setQuantity(qty);
        inv.setFrozenQuantity(frozen);
        inv.setVersion(version);
        return inv;
    }

    @BeforeEach
    void setUp() {
        inventoryMapper = Mockito.mock(InventoryMapper.class);
        inventoryLogMapper = Mockito.mock(InventoryLogMapper.class);
        service = new InventoryService(
                inventoryMapper,
                inventoryLogMapper,
                Mockito.mock(GoodsMapper.class),
                Mockito.mock(WarehouseMapper.class),
                Mockito.mock(LocationMapper.class));
        // InventoryService.getOrCreate 会读取租户上下文（拦截器在真实请求中填充），
        // 单元测试里手动设置；@AfterEach 清理，避免 ThreadLocal 在测试间串味
        TenantContext.setTenantId(1001L);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    // ==================== 方案 B：区分失败原因 ====================

    @Test
    @DisplayName("★ 在库仍够但版本被改过 → 判定为并发冲突（不是库存不足）")
    void versionMismatchIsConflictNotShortage() {
        // given：期望按 version=3 扣，但更新 0 行
        when(inventoryMapper.selectOne(any(Wrapper.class))).thenReturn(inventory(1L, 11L, 15, 0, 3));
        when(inventoryMapper.deductStockWithVersion(anyLong(), anyInt(), anyInt())).thenReturn(0);
        // 回查显示在库仍有 15 件（>= 需求 10），说明只是版本变了
        when(inventoryMapper.selectById(1L)).thenReturn(inventory(1L, 11L, 15, 0, 4));

        var result = service.deductWithVersion(1L, 11L, 9L, 10, "OUT001", 1L, "测试");

        assertFalse(result.success());
        assertEquals(InventoryService.DeductOutcome.CONFLICT, result.outcome(),
                "在库足够时应判定为并发冲突，而不是误报库存不足");
    }

    @Test
    @DisplayName("★ 在库真的不够 → 判定为库存不足")
    void realShortageDetected() {
        when(inventoryMapper.selectOne(any(Wrapper.class))).thenReturn(inventory(2L, 11L, 4, 0, 1));
        when(inventoryMapper.deductStockWithVersion(anyLong(), anyInt(), anyInt())).thenReturn(0);
        when(inventoryMapper.selectById(2L)).thenReturn(inventory(2L, 11L, 4, 0, 1));

        var result = service.deductWithVersion(1L, 11L, 9L, 10, "OUT002", 1L, "测试");

        assertEquals(InventoryService.DeductOutcome.INSUFFICIENT, result.outcome());
        assertEquals(4, result.availableNow(), "应回传真实可用量用于提示缺多少");
    }

    @Test
    @DisplayName("扣减成功时写入库存流水")
    void successWritesLog() {
        when(inventoryMapper.selectOne(any(Wrapper.class))).thenReturn(inventory(3L, 11L, 20, 0, 1));
        when(inventoryMapper.deductStockWithVersion(anyLong(), anyInt(), anyInt())).thenReturn(1);
        when(inventoryMapper.selectById(3L)).thenReturn(inventory(3L, 11L, 10, 0, 2));

        var result = service.deductWithVersion(1L, 11L, 9L, 10, "OUT003", 1L, "测试");

        assertTrue(result.success());
        assertEquals(InventoryService.DeductOutcome.SUCCESS, result.outcome());
        assertEquals(10, result.availableNow());
        verify(inventoryLogMapper, times(1)).insert(any(InventoryLog.class));
    }

    @Test
    @DisplayName("数量为 0 或负数时直接拒绝（负数量出库等于凭空加库存）")
    void nonPositiveQtyRejected() {
        assertThrows(BizException.class,
                () -> service.deductWithVersion(1L, 11L, 9L, 0, "OUT", 1L, ""));
        assertThrows(BizException.class,
                () -> service.deductWithVersion(1L, 11L, 9L, -5, "OUT", 1L, ""));
    }

    // ==================== 跨库位拆分（原实现缺陷）====================

    @Test
    @DisplayName("★ 总库存够但分散在多个库位时，应跨库位扣满而不是失败")
    void splitAcrossLocationsWhenSingleLocationInsufficient() {
        // A 库位 5 件、B 库位 5 件，总 10 件；需求 10 件
        // 原实现只挑第一个库位 → 只能扣 5，失败；正确行为是拆成 5+5
        List<Inventory> candidates = new ArrayList<>();
        candidates.add(inventory(1L, 11L, 5, 0, 0));
        candidates.add(inventory(2L, 12L, 5, 0, 0));
        when(inventoryMapper.selectList(any(Wrapper.class))).thenReturn(candidates);
        when(inventoryMapper.deductStock(anyLong(), anyInt())).thenReturn(1);
        when(inventoryMapper.selectById(anyLong())).thenReturn(inventory(1L, 11L, 0, 0, 1));

        var deductions = service.deductAcrossLocations(1L, 9L, 10, "OUT004", 1L, "测试");

        assertEquals(2, deductions.size(), "应拆分到两个库位");
        assertEquals(10, deductions.stream().mapToInt(InventoryService.LocationDeduction::qty).sum(),
                "扣减总量应等于需求 10");
        verify(inventoryMapper, times(2)).deductStock(anyLong(), anyInt());
    }

    @Test
    @DisplayName("总可用量不足时提前拒绝，不做任何扣减")
    void totalInsufficientRejectedBeforeAnyDeduct() {
        List<Inventory> candidates = new ArrayList<>();
        candidates.add(inventory(1L, 11L, 3, 0, 0));
        candidates.add(inventory(2L, 12L, 2, 0, 0));
        when(inventoryMapper.selectList(any(Wrapper.class))).thenReturn(candidates);

        BizException ex = assertThrows(BizException.class,
                () -> service.deductAcrossLocations(1L, 9L, 10, "OUT005", 1L, "测试"));

        assertTrue(ex.getMessage().contains("库存不足"), ex.getMessage());
        assertTrue(ex.getMessage().contains("5"), "应告知真实可用量：" + ex.getMessage());
        verify(inventoryMapper, never()).deductStock(anyLong(), anyInt());
    }

    @Test
    @DisplayName("冻结量不参与可用库存计算")
    void frozenQuantityExcluded() {
        // 在库 10、冻结 8 → 可用只有 2，需求 5 应判不足
        List<Inventory> candidates = new ArrayList<>();
        candidates.add(inventory(1L, 11L, 10, 8, 0));
        when(inventoryMapper.selectList(any(Wrapper.class))).thenReturn(candidates);

        assertThrows(BizException.class,
                () -> service.deductAcrossLocations(1L, 9L, 5, "OUT006", 1L, "测试"));
    }

    @Test
    @DisplayName("★ 并发抢走库存时抛出异常以回滚整单（不留下扣了一半的脏数据）")
    void concurrentStealRollsBackWholeOrder() {
        List<Inventory> candidates = new ArrayList<>();
        candidates.add(inventory(1L, 11L, 10, 0, 0));
        candidates.add(inventory(2L, 12L, 10, 0, 0));
        when(inventoryMapper.selectList(any(Wrapper.class))).thenReturn(candidates);
        // 第一次扣成功，第二次返回 0（被并发抢走）
        when(inventoryMapper.deductStock(anyLong(), anyInt())).thenReturn(1).thenReturn(0);
        when(inventoryMapper.selectById(anyLong())).thenReturn(inventory(1L, 11L, 0, 0, 1));

        BizException ex = assertThrows(BizException.class,
                () -> service.deductAcrossLocations(1L, 9L, 15, "OUT007", 1L, "测试"));
        assertTrue(ex.getMessage().contains("并发") || ex.getMessage().contains("不足"),
                ex.getMessage());
    }

    @Test
    @DisplayName("需求为 0 或负数时拒绝")
    void nonPositiveNeedRejected() {
        assertThrows(BizException.class,
                () -> service.deductAcrossLocations(1L, 9L, 0, "OUT", 1L, ""));
        assertThrows(BizException.class,
                () -> service.deductAcrossLocations(1L, 9L, -3, "OUT", 1L, ""));
    }

    @Test
    @DisplayName("同一库位够用时不应拆分（只扣一次）")
    void singleLocationSufficesNoSplit() {
        List<Inventory> candidates = new ArrayList<>();
        candidates.add(inventory(1L, 11L, 100, 0, 0));
        when(inventoryMapper.selectList(any(Wrapper.class))).thenReturn(candidates);
        when(inventoryMapper.deductStock(anyLong(), anyInt())).thenReturn(1);
        when(inventoryMapper.selectById(anyLong())).thenReturn(inventory(1L, 11L, 80, 0, 1));

        var deductions = service.deductAcrossLocations(1L, 9L, 20, "OUT008", 1L, "测试");

        assertEquals(1, deductions.size());
        assertEquals(20, deductions.get(0).qty());
        verify(inventoryMapper, times(1)).deductStock(anyLong(), anyInt());
    }
}
