package com.wms.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.wms.common.BizException;
import com.wms.common.PageResult;
import com.wms.common.StocktakingStatus;
import com.wms.dto.StocktakingCreateReq;
import com.wms.dto.StocktakingRealQtyReq;
import com.wms.entity.Inventory;
import com.wms.entity.Stocktaking;
import com.wms.entity.StocktakingItem;
import com.wms.mapper.InventoryMapper;
import com.wms.mapper.StocktakingItemMapper;
import com.wms.mapper.StocktakingMapper;
import com.wms.tenant.TenantContext;
import com.wms.util.BizNoGenerator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 盘点单 Service —— 实现 F13 盘点流程 + 盘盈/盘亏自动计算
 *
 * <p><b>盘点流程：</b>
 * <pre>
 *   草稿(0) --发起盘点--> 盘点中(1) --录入实盘完成--> 待确认(2) --确认--> 已完成(3)
 * </pre>
 *
 * <p><b>三种数量（核心概念）：</b>
 * <ul>
 *   <li><b>book_qty（账面数）</b>：发起盘点时锁定的库存数量。</li>
 *   <li><b>real_qty（实盘数）</b>：员工清点后录入的数量。</li>
 *   <li><b>diff_qty（差异数）</b> = real - book。盘盈为正、盘亏为负。</li>
 * </ul>
 *
 * <p><b>设计要点：</b>
 * <ul>
 *   <li><b>发起盘点锁定账面数</b>：扫描该仓库所有有库存的(库位,SKU)生成明细，book_qty 取当前数量。
 *       之后即使库存变化也不影响本次盘点的账面基准。</li>
 *   <li><b>确认盘点复用 adjust</b>：逐明细调 {@link InventoryService#adjust} 把库存修正到 real_qty，
 *       差异走 ADJUST 流水，实现盘盈加库存/盘亏减库存。</li>
 *   <li><b>状态机校验</b>：草稿→盘点中→待确认→已完成，非法跳转拦截。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StocktakingService {

    private final StocktakingMapper stocktakingMapper;
    private final StocktakingItemMapper stocktakingItemMapper;
    private final InventoryMapper inventoryMapper;
    private final InventoryService inventoryService;

    // ==================== 1. 创建草稿 ====================

    /**
     * 创建盘点草稿（只选仓库，还没生成明细）
     */
    @Transactional
    public Long create(StocktakingCreateReq req, Long operatorId) {
        Stocktaking st = new Stocktaking();
        st.setTenantId(TenantContext.getRequiredTenantId());
        st.setTakeNo(BizNoGenerator.generateUnique("TK", no ->
                stocktakingMapper.countByTakeNo(no) > 0));
        st.setWarehouseId(req.getWarehouseId());
        st.setStatus(StocktakingStatus.DRAFT.getCode());
        st.setOperatorId(operatorId);
        st.setRemark(req.getRemark());
        stocktakingMapper.insert(st);
        return st.getId();
    }

    // ==================== 2. 发起盘点 ====================

    /**
     * 发起盘点：DRAFT -> IN_PROGRESS。
     * 扫描该仓库所有有库存的(库位,SKU)，生成明细并锁定 book_qty。
     */
    @Transactional
    public void start(Long id, Long operatorId) {
        Stocktaking st = getOwned(id);
        checkTransit(st, StocktakingStatus.IN_PROGRESS);

        // 扫描该仓库有库存的记录（拦截器自动拼 tenant_id）
        List<Inventory> inventories = inventoryMapper.selectList(new LambdaQueryWrapper<Inventory>()
                .eq(Inventory::getWarehouseId, st.getWarehouseId())
                .gt(Inventory::getQuantity, 0)
                .orderByAsc(Inventory::getId));
        if (inventories.isEmpty()) {
            throw new BizException(400, "仓库下没有需要盘点的库存");
        }

        // 为每个有库存的(库位,SKU)生成一条明细，book_qty 锁定当前数量
        for (Inventory inv : inventories) {
            StocktakingItem item = new StocktakingItem();
            item.setTenantId(st.getTenantId());
            item.setStocktakingId(st.getId());
            item.setGoodsId(inv.getGoodsId());
            item.setLocationId(inv.getLocationId());
            item.setBookQty(inv.getQuantity());
            item.setRealQty(null);   // 等录入
            item.setDiffQty(null);
            stocktakingItemMapper.insert(item);
        }

        st.setStatus(StocktakingStatus.IN_PROGRESS.getCode());
        stocktakingMapper.updateById(st);
    }

    // ==================== 3. 录入实盘 ====================

    /**
     * 录入实盘数量：对某条明细设 real_qty，自动算 diff = real - book。
     * 只有"盘点中"状态能录入。
     */
    @Transactional
    public void enterRealQty(Long stocktakingId, StocktakingRealQtyReq req, Long operatorId) {
        Stocktaking st = getOwned(stocktakingId);
        // 必须在盘点中才能录入
        StocktakingStatus cur = StocktakingStatus.fromCode(st.getStatus());
        if (cur != StocktakingStatus.IN_PROGRESS) {
            throw new BizException(400, "当前状态[" + cur.getDesc() + "]不允许录入实盘，需先发起盘点");
        }

        StocktakingItem item = stocktakingItemMapper.selectById(req.getItemId());
        if (item == null || !item.getStocktakingId().equals(stocktakingId)) {
            throw new BizException(404, "盘点明细不存在");
        }
        item.setRealQty(req.getRealQty());
        item.setDiffQty(req.getRealQty() - item.getBookQty());
        stocktakingItemMapper.updateById(item);
    }

    /**
     * 完成实盘录入：IN_PROGRESS -> PENDING_CONFIRM。
     * 校验所有明细都已录入实盘（否则不能进入待确认）。
     */
    @Transactional
    public void finishEntry(Long id, Long operatorId) {
        Stocktaking st = getOwned(id);
        checkTransit(st, StocktakingStatus.PENDING_CONFIRM);

        List<StocktakingItem> items = listItems(id);
        for (StocktakingItem item : items) {
            if (item.getRealQty() == null) {
                throw new BizException(400, "还有明细未录入实盘（明细ID=" + item.getId() + "）");
            }
        }
        st.setStatus(StocktakingStatus.PENDING_CONFIRM.getCode());
        stocktakingMapper.updateById(st);
    }

    // ==================== 4. 确认盘点 ====================

    /**
     * 确认盘点：PENDING_CONFIRM -> DONE。
     * 逐明细调 InventoryService.adjust 把库存修正到 real_qty，写 ADJUST 差异流水。
     * 盘盈(+diff)自动加库存，盘亏(-diff)自动减库存。
     */
    @Transactional
    public int confirm(Long id, Long operatorId) {
        Stocktaking st = getOwned(id);
        checkTransit(st, StocktakingStatus.DONE);

        List<StocktakingItem> items = listItems(id);
        int adjusted = 0;
        for (StocktakingItem item : items) {
            if (item.getRealQty() == null) {
                throw new BizException(400, "还有明细未录入实盘，无法确认（明细ID=" + item.getId() + "）");
            }
            // diff = real - book，为 0 跳过（无差异不记流水）
            int diff = item.getRealQty() - item.getBookQty();
            if (diff == 0) {
                continue;
            }
            // location_id 可能为空；为空时用该仓库第一个该商品有库存的库位
            Long locationId = resolveLocation(st.getWarehouseId(), item.getGoodsId(), item.getLocationId());
            // 修正到 real_qty（adjust 内部处理加/减 + 写 ADJUST 流水）
            inventoryService.adjust(st.getWarehouseId(), locationId, item.getGoodsId(),
                    item.getRealQty(), st.getTakeNo(), operatorId,
                    "盘点单 " + st.getTakeNo() + " 修正");
            adjusted++;
        }

        st.setStatus(StocktakingStatus.DONE.getCode());
        st.setConfirmTime(LocalDateTime.now());
        stocktakingMapper.updateById(st);
        return adjusted;
    }

    // ==================== 5. 分页 / 详情 ====================

    public PageResult<Stocktaking> page(Integer pageNum, Integer pageSize, String takeNo, Integer status) {
        LambdaQueryWrapper<Stocktaking> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(takeNo)) {
            wrapper.like(Stocktaking::getTakeNo, takeNo);
        }
        if (status != null) {
            wrapper.eq(Stocktaking::getStatus, status);
        }
        wrapper.orderByDesc(Stocktaking::getCreateTime);

        IPage<Stocktaking> page = stocktakingMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        return PageResult.of(page.getTotal(), page.getRecords());
    }

    public Map<String, Object> detail(Long id) {
        Stocktaking st = getOwned(id);
        Map<String, Object> result = new HashMap<>();
        result.put("header", st);
        result.put("items", listItems(id));
        return result;
    }

    // ==================== 内部方法 ====================

    private Stocktaking getOwned(Long id) {
        Stocktaking st = stocktakingMapper.selectById(id);
        if (st == null) {
            throw new BizException(404, "盘点单不存在");
        }
        return st;
    }

    private void checkTransit(Stocktaking st, StocktakingStatus target) {
        StocktakingStatus cur = StocktakingStatus.fromCode(st.getStatus());
        if (!cur.canTransitTo(target)) {
            throw new BizException(400,
                    "盘点单状态不允许从[" + cur.getDesc() + "]变更为[" + target.getDesc() + "]");
        }
    }

    private List<StocktakingItem> listItems(Long stocktakingId) {
        return stocktakingItemMapper.selectList(new LambdaQueryWrapper<StocktakingItem>()
                .eq(StocktakingItem::getStocktakingId, stocktakingId)
                .orderByAsc(StocktakingItem::getId));
    }

    /**
     * 确定盘点的目标库位：明细有 location_id 用之，否则取该仓库下该商品第一个有库存的库位。
     */
    private Long resolveLocation(Long warehouseId, Long goodsId, Long itemLocationId) {
        if (itemLocationId != null) {
            return itemLocationId;
        }
        List<Inventory> list = inventoryMapper.selectList(new LambdaQueryWrapper<Inventory>()
                .eq(Inventory::getWarehouseId, warehouseId)
                .eq(Inventory::getGoodsId, goodsId)
                .orderByAsc(Inventory::getId));
        if (!list.isEmpty()) {
            return list.get(0).getLocationId();
        }
        throw new BizException(400, "商品 " + goodsId + " 在仓库下无库存记录，无法盘点");
    }
}
