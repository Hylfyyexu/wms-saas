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

    /** 批量查询分片大小：单次 IN 的 ID 太多会撑爆 SQL 长度并让索引失效 */
    private static final int BATCH_SIZE = 500;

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
     * 扣减结果（W3 方案 B）：把「更新 0 行」的两种含义显式区分开。
     */
    public enum DeductOutcome {
        /** 扣减成功 */
        SUCCESS,
        /** 库存确实不足（当前在库 &lt; 需求）—— 业务上无法完成，需要补货 */
        INSUFFICIENT,
        /** 并发冲突（在库仍够，只是版本被其他事务改过）—— 业务上可完成，重试即可 */
        CONFLICT
    }

    /** 扣减结果 + 说明，供调用方组织精确的提示语 */
    public record DeductResult(DeductOutcome outcome, int availableBefore, int availableNow) {
        public boolean success() {
            return outcome == DeductOutcome.SUCCESS;
        }
    }

    /**
     * 出库扣减（乐观锁版，W3 方案 B）—— 能区分「库存不足」与「并发冲突」。
     *
     * <h3>与 {@link #deduct} 的区别</h3>
     * {@code deduct} 走不带 version 的条件更新：只要库存够就必定成功（无假失败），
     * 但失败时只能笼统报「库存不足」。本方法额外带上 version 条件，失败后
     * <b>回查一次当前库存</b>把两种失败原因区分开：
     * <ul>
     *   <li>回查显示在库仍 ≥ 需求 → 是<b>并发冲突</b>，提示用户「请重试」而不是误导他去补货；</li>
     *   <li>回查显示在库 &lt; 需求 → 真的是<b>库存不足</b>，如实告知缺多少。</li>
     * </ul>
     *
     * <p><b>代价</b>：并发下会有一部分请求拿到 0 行（版本已被别人改）而需要重试，
     * 吞吐不如无条件版。所以本项目<b>默认仍用 {@code deduct}</b>，
     * 本方法用于需要给用户精确错误提示的场景。
     *
     * @return 扣减结果；调用方据 {@link DeductOutcome} 组织提示语
     */
    @Transactional
    public DeductResult deductWithVersion(Long warehouseId, Long locationId, Long goodsId, int qty,
                                          String refNo, Long operatorId, String remark) {
        if (qty <= 0) {
            throw new BizException(400, "出库数量必须大于0");
        }
        Inventory inv = getOrCreate(warehouseId, locationId, goodsId);
        int before = inv.getQuantity();

        int row = inventoryMapper.deductStockWithVersion(inv.getId(), inv.getVersion(), qty);
        if (row == 1) {
            writeLog(inv, "OUT", -qty, before, refNo, operatorId, remark);
            return new DeductResult(DeductOutcome.SUCCESS, before, before - qty);
        }

        // 更新 0 行：回查当前库存，区分「真的不足」与「版本冲突」
        Inventory latest = inventoryMapper.selectById(inv.getId());
        int now = latest == null ? 0 : latest.getQuantity();
        if (now >= qty) {
            log.info("[inventory] 扣减遇到并发冲突 goodsId={} 期望版本={} 当前在库={} 需求={}",
                    goodsId, inv.getVersion(), now, qty);
            return new DeductResult(DeductOutcome.CONFLICT, before, now);
        }
        return new DeductResult(DeductOutcome.INSUFFICIENT, before, now);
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

    // ==================== 跨库位扣减（W3 修复）====================

    /** 跨库位扣减的记录：某库位实际扣了多少 */
    public record LocationDeduction(Long locationId, int qty) {}

    /**
     * 跨库位扣减：把一笔出库需求拆分到该仓库下多个库位。
     *
     * <h3>要解决什么问题</h3>
     * 原实现只挑「该仓库下该商品有库存的<b>第一个</b>库位」扣减。当商品分散在多个库位时
     * （例如 A 库位 5 件、B 库位 5 件，总库存 10 件），出库 10 件会在单库位上失败 ——
     * 而整单预检看到的是 <b>仓库级总可用量 10 件 ≥ 需求 10 件</b>，
     * 于是出现「预检说够、扣减说不够」的自相矛盾，用户被告知"库存不足"却明明查得到 10 件。
     *
     * <p>本方法按库存量升序（先扣小库位，尽量不拆散大库位）逐个扣减，
     * 直到满足需求或全部库位耗尽。任一行扣减失败（被并发抢走）则<b>抛异常回滚整单</b>，
     * 保证"要么全出、要么全不出"。
     *
     * @param needed 需要的总数量
     * @return 实际扣减明细（哪个库位扣了多少），用于流水与审计
     */
    @Transactional
    public List<LocationDeduction> deductAcrossLocations(Long warehouseId, Long goodsId, int needed,
                                                        String refNo, Long operatorId, String remark) {
        if (needed <= 0) {
            throw new BizException(400, "出库数量必须大于0");
        }
        // 定位所有有可用库存的库位；先扣小库位，避免把小库位永远剩着
        List<Inventory> candidates = inventoryMapper.selectList(new LambdaQueryWrapper<Inventory>()
                .eq(Inventory::getWarehouseId, warehouseId)
                .eq(Inventory::getGoodsId, goodsId)
                .orderByAsc(Inventory::getQuantity)
                .orderByAsc(Inventory::getId));

        int totalAvailable = candidates.stream()
                .mapToInt(i -> i.getQuantity() - i.getFrozenQuantity())
                .sum();
        if (totalAvailable < needed) {
            throw new BizException(400, "库存不足：需求 " + needed + "，仓库可用 " + totalAvailable);
        }

        List<LocationDeduction> deductions = new ArrayList<>();
        int remaining = needed;
        StringBuilder plan = new StringBuilder();

        for (Inventory inv : candidates) {
            if (remaining <= 0) {
                break;
            }
            int avail = inv.getQuantity() - inv.getFrozenQuantity();
            if (avail <= 0) {
                continue;
            }
            int take = Math.min(avail, remaining);
            int before = inv.getQuantity();
            int row = inventoryMapper.deductStock(inv.getId(), take);
            if (row != 1) {
                // 条件更新失败 = 这一瞬间被其他事务抢走了，整单回滚（@Transactional）
                throw new BizException(400, "库存不足或并发冲突，请刷新后重试");
            }
            writeLog(inv, "OUT", -take, before, refNo, operatorId,
                    remark + "（库位 " + inv.getLocationId() + "）");
            deductions.add(new LocationDeduction(inv.getLocationId(), take));
            if (plan.length() > 0) {
                plan.append(" + ");
            }
            plan.append("库位").append(inv.getLocationId()).append("×").append(take);
            remaining -= take;
        }

        if (remaining > 0) {
            // 理论上不可达（总量已校验），保留兜底防止逻辑改错后静默少扣
            throw new BizException(400, "库存不足，仍有 " + remaining + " 件未满足");
        }
        log.info("[inventory] 跨库位扣减完成 goodsId={} 需求={} 拆分={}", goodsId, needed, plan);
        return deductions;
    }

    // ==================== 内部方法 ====================

    /**
     * 批量按 ID 预取实体，返回 id → 实体的 Map（W4 消除 N+1 用）。
     *
     * <p>要点：
     * <ul>
     *   <li>过滤掉 null 与重复 ID，避免 {@code selectBatchIds} 拼出非法 SQL 或重复结果；</li>
     *   <li>ID 集合为空时直接返回空 Map，**不发起查询**（这是批量化的关键收益）；</li>
     *   <li>分片查询：单次 IN 的 ID 过多会撑爆 SQL 长度并让索引失效，
     *       按 {@value #BATCH_SIZE} 一批拆开。</li>
     * </ul>
     */
    private <T> Map<Long, T> loadByIds(com.baomidou.mybatisplus.core.mapper.BaseMapper<T> mapper,
                                       java.util.stream.Stream<Long> idStream) {
        java.util.Set<Long> ids = idStream
                .filter(java.util.Objects::nonNull)
                .collect(java.util.stream.Collectors.toSet());
        if (ids.isEmpty()) {
            return java.util.Collections.emptyMap();
        }
        Map<Long, T> map = new HashMap<>(ids.size());
        List<Long> all = new ArrayList<>(ids);
        for (int i = 0; i < all.size(); i += BATCH_SIZE) {
            List<Long> chunk = all.subList(i, Math.min(i + BATCH_SIZE, all.size()));
            for (T entity : mapper.selectBatchIds(chunk)) {
                Long id = extractId(entity);
                if (id != null) {
                    map.put(id, entity);
                }
            }
        }
        return map;
    }

    /** 从实体上取主键 ID（用 MyBatis-Plus 的 TableInfo 反射，避免为每个实体写一遍） */
    private <T> Long extractId(T entity) {
        if (entity == null) {
            return null;
        }
        try {
            var tableInfo = com.baomidou.mybatisplus.core.metadata.TableInfoHelper
                    .getTableInfo(entity.getClass());
            if (tableInfo != null && tableInfo.getKeyProperty() != null) {
                var field = entity.getClass().getDeclaredField(tableInfo.getKeyProperty());
                field.setAccessible(true);
                Object v = field.get(entity);
                return v instanceof Long l ? l : (v instanceof Number n ? n.longValue() : null);
            }
        } catch (Exception e) {
            log.warn("[inventory] 提取实体主键失败 {}: {}", entity.getClass().getSimpleName(), e.getMessage());
        }
        return null;
    }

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
     *
     * <h3>W4 性能修复：消除 N+1 查询</h3>
     * 原实现在循环里对每条库存记录各查一次仓库、库位、商品 ——
     * {@code 3 × pageSize + 1} 条 SQL（pageSize=20 时是 61 条）。
     * 现在改为：先收集本页所有 ID，用 {@code selectBatchIds} 一次性批量取，
     * 再在内存中组装 —— 固定为 <b>4 条 SQL</b>，与 pageSize 无关。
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

        // ---- 批量预取关联数据（4 条 SQL 取代 3N+1 条）----
        Map<Long, Warehouse> warehouseMap = loadByIds(
                warehouseMapper, page.getRecords().stream().map(Inventory::getWarehouseId));
        Map<Long, Location> locationMap = loadByIds(
                locationMapper, page.getRecords().stream().map(Inventory::getLocationId));
        Map<Long, Goods> goodsMap = loadByIds(
                goodsMapper, page.getRecords().stream().map(Inventory::getGoodsId));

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

            Warehouse w = warehouseMap.get(inv.getWarehouseId());
            Location l = locationMap.get(inv.getLocationId());
            Goods g = goodsMap.get(inv.getGoodsId());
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
