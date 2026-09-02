package com.wms.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.wms.common.BizException;
import com.wms.common.PageResult;
import com.wms.entity.Goods;
import com.wms.entity.Inventory;
import com.wms.entity.InventoryLog;
import com.wms.entity.Location;
import com.wms.entity.Warehouse;
import com.wms.mapper.GoodsMapper;
import com.wms.mapper.InventoryLogMapper;
import com.wms.mapper.InventoryMapper;
import com.wms.mapper.LocationMapper;
import com.wms.mapper.WarehouseMapper;
import com.wms.tenant.TenantContext;
import com.wms.util.BizNoGenerator;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 库存服务 —— <b>项目核心，D-001 的唯一入口</b>
 *
 * <p><b>设计原则：</b>
 * <ul>
 *   <li>全项目只有这里能改 inventory.quantity，其他任何 Service 都不允许碰（STEP-07 代码评审点）。</li>
 *   <li>每个方法 = 定位库存记录 → 原子 UPDATE（防超卖）→ 写流水（留痕）。</li>
 *   <li>@Transactional 保证"改库存 + 写流水"要么都成功要么都回滚，不会出现改了库存没记流水。</li>
 * </ul>
 *
 * <p><b>防超卖机制（重点）：</b>
 * 扣减用 InventoryMapper.deductStock 这条原子 UPDATE：
 * {@code ... WHERE id=? AND version=? AND quantity>=?}
 * MySQL 行锁让并发扣减串行执行，quantity>=? 条件保证库存不够时更新 0 行（不超卖）。
 *
 * <p><b>流水类型对应（change_type）：</b>
 * IN 入库 / OUT 出库 / ADJUST 盘点调整 / FREEZE 冻结 / UNFREEZE 解冻
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InventoryService {

    private final InventoryMapper inventoryMapper;
    private final InventoryLogMapper inventoryLogMapper;
    private final GoodsMapper goodsMapper;
    private final WarehouseMapper warehouseMapper;
    private final LocationMapper locationMapper;

    // ==================== 核心五方法 ====================

    /**
     * 入库：增加在库数量（采购入库 / 退货入库）
     *
     * @return 变更后数量
     */
    @Transactional
    public int add(Long warehouseId, Long locationId, Long goodsId, int qty,
                   String refNo, Long operatorId, String remark) {
        if (qty <= 0) {
            throw new BizException(400, "入库数量必须大于0");
        }
        Inventory inv = getOrCreate(warehouseId, locationId, goodsId);
        int before = inv.getQuantity();
        int row = inventoryMapper.addStock(inv.getId(), qty);
        if (row != 1) {
            throw new BizException(500, "入库失败");
        }
        writeLog(inv, "IN", qty, before, refNo, operatorId, remark);
        return before + qty;
    }

    /**
     * 出库扣减：只在库减少（D-001 唯一入口，被出库单 execute 调用）
     * 防超卖：原子 UPDATE，库存不足返回 0 行 → 抛异常。
     *
     * @return 变更后数量
     */
    @Transactional
    public int deduct(Long warehouseId, Long locationId, Long goodsId, int qty,
                      String refNo, Long operatorId, String remark) {
        if (qty <= 0) {
            throw new BizException(400, "出库数量必须大于0");
        }
        Inventory inv = getOrCreate(warehouseId, locationId, goodsId);
        int before = inv.getQuantity();
        int row = inventoryMapper.deductStock(inv.getId(), qty);
        if (row != 1) {
            throw new BizException(400, "库存不足，当前可用 " + before);
        }
        writeLog(inv, "OUT", -qty, before, refNo, operatorId, remark);
        return before - qty;
    }

    /**
     * 冻结：拣货占用（只改 frozen_quantity，D-001）
     * 校验"可用量 (quantity - frozen_quantity) >= qty"，防止超冻。
     */
    @Transactional
    public void freeze(Long warehouseId, Long locationId, Long goodsId, int qty,
                       String refNo, Long operatorId, String remark) {
        if (qty <= 0) {
            throw new BizException(400, "冻结数量必须大于0");
        }
        Inventory inv = getOrCreate(warehouseId, locationId, goodsId);
        int row = inventoryMapper.freezeStock(inv.getId(), qty);
        if (row != 1) {
            int available = inv.getQuantity() - inv.getFrozenQuantity();
            throw new BizException(400, "可用库存不足，当前可用 " + available);
        }
        writeLog(inv, "FREEZE", qty, inv.getQuantity(), refNo, operatorId, remark);
    }

    /**
     * 解冻：拣货取消/出库扣减时（只改 frozen_quantity）
     */
    @Transactional
    public void unfreeze(Long warehouseId, Long locationId, Long goodsId, int qty,
                         String refNo, Long operatorId, String remark) {
        if (qty <= 0) {
            throw new BizException(400, "解冻数量必须大于0");
        }
        Inventory inv = getOrCreate(warehouseId, locationId, goodsId);
        int row = inventoryMapper.unfreezeStock(inv.getId(), qty);
        if (row != 1) {
            throw new BizException(400, "解冻失败，冻结数量不足");
        }
        writeLog(inv, "UNFREEZE", -qty, inv.getQuantity(), refNo, operatorId, remark);
    }

    /**
     * 盘点调整：修正库存到目标值（盘点盈 / 盘点亏）
     * 差异 = target - 当前量，调整 quantity。
     *
     * @return 调整后的数量
     */
    @Transactional
    public int adjust(Long warehouseId, Long locationId, Long goodsId, int targetQty,
                      String refNo, Long operatorId, String remark) {
        if (targetQty < 0) {
            throw new BizException(400, "盘点数量不能为负");
        }
        Inventory inv = getOrCreate(warehouseId, locationId, goodsId);
        int before = inv.getQuantity();
        int diff = targetQty - before;
        if (diff == 0) {
            return before; // 无变化，不记流水
        }
        if (diff > 0) {
            inventoryMapper.addStock(inv.getId(), diff);
        } else {
            // 盘亏：扣减，要校验库存足够
            int row = inventoryMapper.deductStock(inv.getId(), -diff);
            if (row != 1) {
                throw new BizException(400, "盘点调整失败，库存不足");
            }
        }
        writeLog(inv, "ADJUST", diff, before, refNo, operatorId, remark);
        return targetQty;
    }

    // ==================== 内部方法 ====================

    /**
     * 定位库存记录，不存在则创建（懒初始化）
     * 用唯一索引 (tenant_id, warehouse_id, location_id, goods_id) 定位。
     */
    private Inventory getOrCreate(Long warehouseId, Long locationId, Long goodsId) {
        Long tenantId = TenantContext.getRequiredTenantId();
        Inventory inv = inventoryMapper.selectOne(new LambdaQueryWrapper<Inventory>()
                .eq(Inventory::getTenantId, tenantId)
                .eq(Inventory::getWarehouseId, warehouseId)
                .eq(Inventory::getLocationId, locationId)
                .eq(Inventory::getGoodsId, goodsId));
        if (inv == null) {
            // 并发创建防重：先插入，若唯一索引冲突说明已被别的线程建了，重新查
            inv = new Inventory();
            inv.setTenantId(tenantId);
            inv.setWarehouseId(warehouseId);
            inv.setLocationId(locationId);
            inv.setGoodsId(goodsId);
            inv.setQuantity(0);
            inv.setFrozenQuantity(0);
            inv.setVersion(0);
            try {
                inventoryMapper.insert(inv);
            } catch (Exception e) {
                inv = inventoryMapper.selectOne(new LambdaQueryWrapper<Inventory>()
                        .eq(Inventory::getTenantId, tenantId)
                        .eq(Inventory::getWarehouseId, warehouseId)
                        .eq(Inventory::getLocationId, locationId)
                        .eq(Inventory::getGoodsId, goodsId));
            }
        }
        return inv;
    }

    /**
     * 写库存流水
     * 注意：流水里记录的是"变更前后 quantity"，FREEZE/UNFREEZE 虽不改变 quantity，
     * 但记录 frozen 相关语义靠 change_type 区分，before/after 仍记 quantity（对账一致）。
     */
    private void writeLog(Inventory inv, String changeType, int changeQty,
                          int beforeQty, String refNo, Long operatorId, String remark) {
        // 重新查一次拿到最新的 after_qty（原子 UPDATE 之后）
        Inventory latest = inventoryMapper.selectById(inv.getId());
        InventoryLog log = new InventoryLog();
        log.setTenantId(inv.getTenantId());
        log.setWarehouseId(inv.getWarehouseId());
        log.setLocationId(inv.getLocationId());
        log.setGoodsId(inv.getGoodsId());
        log.setChangeType(changeType);
        log.setChangeQty(changeQty);
        log.setBeforeQty(beforeQty);
        log.setAfterQty(latest == null ? beforeQty + changeQty : latest.getQuantity());
        log.setRefNo(refNo);
        log.setOperatorId(operatorId);
        log.setRemark(remark);
        inventoryLogMapper.insert(log);
    }

    // ==================== 查询 ====================

    /**
     * 库存分页查询（追加仓库/库位/商品名称）。租户隔离由拦截器自动完成。
     */
    public PageResult<Map<String, Object>> page(Integer pageNum, Integer pageSize,
                                        Long warehouseId, Long goodsId, Integer lowStock) {
        LambdaQueryWrapper<Inventory> wrapper = new LambdaQueryWrapper<>();
        if (warehouseId != null) {
            wrapper.eq(Inventory::getWarehouseId, warehouseId);
        }
        if (goodsId != null) {
            wrapper.eq(Inventory::getGoodsId, goodsId);
        }
        if (lowStock != null && lowStock == 1) {
            // 只看可用量低于安全库存的（先在 SQL 层过滤出全部，再在内存里按商品安全库存判断）
            wrapper.gt(Inventory::getQuantity, 0);
        }
        wrapper.orderByDesc(Inventory::getUpdateTime);
        IPage<Inventory> page = inventoryMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);

        List<Map<String, Object>> vos = new ArrayList<>();
        for (Inventory inv : page.getRecords()) {
            Map<String, Object> vo = new HashMap<>();
            vo.put("id", inv.getId());
            vo.put("warehouseId", inv.getWarehouseId());
            vo.put("locationId", inv.getLocationId());
            vo.put("goodsId", inv.getGoodsId());
            vo.put("quantity", inv.getQuantity());
            vo.put("frozenQuantity", inv.getFrozenQuantity());
            vo.put("availableQuantity", inv.getQuantity() - inv.getFrozenQuantity());

            Warehouse w = inv.getWarehouseId() != null ? warehouseMapper.selectById(inv.getWarehouseId()) : null;
            Location l = inv.getLocationId() != null ? locationMapper.selectById(inv.getLocationId()) : null;
            Goods g = inv.getGoodsId() != null ? goodsMapper.selectById(inv.getGoodsId()) : null;
            vo.put("warehouseName", w != null ? w.getName() : null);
            vo.put("warehouseCode", w != null ? w.getWarehouseCode() : null);
            vo.put("locationCode", l != null ? l.getLocationCode() : null);
            vo.put("goodsName", g != null ? g.getName() : null);
            vo.put("skuCode", g != null ? g.getSkuCode() : null);
            vo.put("safetyStock", g != null ? g.getSafetyStock() : null);

            if (lowStock != null && lowStock == 1) {
                int safety = g != null && g.getSafetyStock() != null ? g.getSafetyStock() : 0;
                if (((Number) vo.get("availableQuantity")).intValue() >= safety) {
                    continue; // 过滤掉不缺货的
                }
            }
            vos.add(vo);
        }
        return PageResult.of(page.getTotal(), vos);
    }
}
