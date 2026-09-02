package com.wms.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.wms.entity.Goods;
import com.wms.entity.Inventory;
import com.wms.entity.InventoryLog;
import com.wms.entity.Picking;
import com.wms.entity.Warehouse;
import com.wms.mapper.GoodsMapper;
import com.wms.mapper.InventoryLogMapper;
import com.wms.mapper.InventoryMapper;
import com.wms.mapper.PickingMapper;
import com.wms.mapper.WarehouseMapper;
import com.wms.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * BI 统计分析服务（二期 STEP-18 大屏）
 *
 * <p><b>设计原则（与 Agent ToolExecutor.getLowStockSkus 一致）：</b>
 * <ol>
 *   <li>不写任何自定义 SQL / XML —— 全部走 MyBatis-Plus {@code LambdaQueryWrapper}；</li>
 *   <li>租户隔离由 {@code TenantLineInnerInterceptor} 自动追加 {@code tenant_id} 条件，本类只负责业务聚合；</li>
 *   <li>数据量在中后台量级，采用「全量 selectList + 内存聚合」策略，逻辑清晰、可测试，避免维护复杂 SQL。</li>
 * </ol>
 *
 * <p><b>指标口径：</b>
 * <ul>
 *   <li>在库量 = Σ inventory.quantity；可用量 = Σ(inventory.quantity - inventory.frozen_quantity)。</li>
 *   <li>出入库趋势取自 inventory_log：IN 为正、OUT 取绝对值（兼容 OUT 为负数的存储约定）。</li>
 *   <li>动销率 = 统计周期内产生过 OUT 流水的上架 SKU 数 / 上架 SKU 总数。</li>
 *   <li>滞销 TOP = 距最近一次库存流水天数最长的上架 SKU（从未动销排最前）。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StatisticsService {

    private static final String CHANGE_IN = "IN";
    private static final String CHANGE_OUT = "OUT";

    private final WarehouseMapper warehouseMapper;
    private final GoodsMapper goodsMapper;
    private final InventoryMapper inventoryMapper;
    private final InventoryLogMapper inventoryLogMapper;
    private final PickingMapper pickingMapper;

    // ==================== 1. 总览 KPI ====================

    /**
     * 大屏总览卡片：仓库数 / 上架 SKU 数 / 在库总量 / 可用量 / 冻结量 / 待拣货单数 / 低库存条目数。
     */
    @Transactional(readOnly = true)
    public Map<String, Object> overview() {
        Long tenantId = TenantContext.getRequiredTenantId();

        long warehouseCount = warehouseMapper.selectCount(new LambdaQueryWrapper<Warehouse>()
                .eq(Warehouse::getTenantId, tenantId).eq(Warehouse::getStatus, 1));
        long skuCount = goodsMapper.selectCount(new LambdaQueryWrapper<Goods>()
                .eq(Goods::getTenantId, tenantId).eq(Goods::getStatus, 1));

        List<Inventory> invs = inventoryMapper.selectList(new LambdaQueryWrapper<Inventory>()
                .eq(Inventory::getTenantId, tenantId));
        int totalQty = 0, frozenQty = 0;
        for (Inventory inv : invs) {
            totalQty += nullToZero(inv.getQuantity());
            frozenQty += nullToZero(inv.getFrozenQuantity());
        }
        int availableQty = totalQty - frozenQty;

        long waitPickCount = pickingMapper.selectCount(new LambdaQueryWrapper<Picking>()
                .eq(Picking::getTenantId, tenantId).eq(Picking::getStatus, 0));

        Map<String, Integer> availableMap = buildAvailableMap(tenantId, null);
        int lowStockCount = countLowStock(tenantId, availableMap);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("warehouseCount", warehouseCount);
        data.put("skuCount", skuCount);
        data.put("totalQty", totalQty);
        data.put("availableQty", availableQty);
        data.put("frozenQty", frozenQty);
        data.put("waitPickCount", waitPickCount);
        data.put("lowStockCount", lowStockCount);
        return data;
    }

    // ==================== 2. 出入库趋势 ====================

    /**
     * 最近 days 天出入库量趋势（按天归并），缺失日期补 0，便于折线图连续渲染。
     *
     * @param days 统计天数（默认 30）
     */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> inOutTrend(int days) {
        if (days <= 0) {
            days = 30;
        }
        Long tenantId = TenantContext.getRequiredTenantId();
        LocalDateTime from = LocalDateTime.now().minusDays(days);

        List<InventoryLog> logs = inventoryLogMapper.selectList(new LambdaQueryWrapper<InventoryLog>()
                .eq(InventoryLog::getTenantId, tenantId)
                .in(InventoryLog::getChangeType, CHANGE_IN, CHANGE_OUT)
                .ge(InventoryLog::getCreateTime, from)
                .orderByAsc(InventoryLog::getCreateTime));

        // 按日期归并
        Map<LocalDate, int[]> byDate = new LinkedHashMap<>();
        for (InventoryLog lg : logs) {
            LocalDate d = lg.getCreateTime() == null ? null : lg.getCreateTime().toLocalDate();
            if (d == null) {
                continue;
            }
            int[] agg = byDate.computeIfAbsent(d, k -> new int[2]); // [in, out]
            int qty = Math.abs(nullToZero(lg.getChangeQty()));
            if (CHANGE_IN.equals(lg.getChangeType())) {
                agg[0] += qty;
            } else if (CHANGE_OUT.equals(lg.getChangeType())) {
                agg[1] += qty;
            }
        }

        // 生成连续日期序列（含补零）
        List<Map<String, Object>> result = new ArrayList<>();
        LocalDate end = LocalDate.now();
        LocalDate start = end.minusDays(days - 1);
        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
            int[] agg = byDate.getOrDefault(d, new int[2]);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("date", d.toString());
            row.put("inQty", agg[0]);
            row.put("outQty", agg[1]);
            result.add(row);
        }
        return result;
    }

    // ==================== 3. 各仓库库存 ====================

    /**
     * 各（启用）仓库的库存分布：在库总量 / 可用量 / SKU 数。
     */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> warehouseStock() {
        Long tenantId = TenantContext.getRequiredTenantId();
        List<Warehouse> warehouses = warehouseMapper.selectList(new LambdaQueryWrapper<Warehouse>()
                .eq(Warehouse::getTenantId, tenantId).eq(Warehouse::getStatus, 1)
                .orderByAsc(Warehouse::getId));
        List<Inventory> invs = inventoryMapper.selectList(new LambdaQueryWrapper<Inventory>()
                .eq(Inventory::getTenantId, tenantId));

        Map<Long, int[]> agg = new LinkedHashMap<>(); // warehouseId -> [totalQty, availableQty, skuCount]
        Map<Long, java.util.Set<Long>> goodsSet = new LinkedHashMap<>();
        for (Inventory inv : invs) {
            int[] a = agg.computeIfAbsent(inv.getWarehouseId(), k -> new int[3]);
            int q = nullToZero(inv.getQuantity());
            int avail = q - nullToZero(inv.getFrozenQuantity());
            a[0] += q;
            a[1] += avail;
            goodsSet.computeIfAbsent(inv.getWarehouseId(), k -> new java.util.HashSet<>()).add(inv.getGoodsId());
        }

        List<Map<String, Object>> result = new ArrayList<>();
        for (Warehouse w : warehouses) {
            int[] a = agg.getOrDefault(w.getId(), new int[3]);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("warehouseId", w.getId());
            row.put("warehouseCode", w.getWarehouseCode());
            row.put("warehouseName", w.getName());
            row.put("totalQty", a[0]);
            row.put("availableQty", a[1]);
            row.put("skuCount", goodsSet.getOrDefault(w.getId(), java.util.Collections.emptySet()).size());
            result.add(row);
        }
        return result;
    }

    // ==================== 4. 滞销 TOP ====================

    /**
     * 滞销 TOP（按距最近一次库存流水的天数降序）。从未产生流水的 SKU 排最前。
     *
     * @param topN 返回条数（默认 10）
     */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> slowMoving(int topN) {
        if (topN <= 0) {
            topN = 10;
        }
        Long tenantId = TenantContext.getRequiredTenantId();
        List<Goods> goodsList = goodsMapper.selectList(new LambdaQueryWrapper<Goods>()
                .eq(Goods::getTenantId, tenantId).eq(Goods::getStatus, 1));
        Map<String, Integer> availableMap = buildAvailableMap(tenantId, null);

        // 每个商品的最后流水时间
        List<InventoryLog> logs = inventoryLogMapper.selectList(new LambdaQueryWrapper<InventoryLog>()
                .eq(InventoryLog::getTenantId, tenantId));
        Map<Long, LocalDateTime> lastChange = new LinkedHashMap<>();
        for (InventoryLog lg : logs) {
            if (lg.getGoodsId() == null || lg.getCreateTime() == null) {
                continue;
            }
            LocalDateTime cur = lastChange.get(lg.getGoodsId());
            if (cur == null || lg.getCreateTime().isAfter(cur)) {
                lastChange.put(lg.getGoodsId(), lg.getCreateTime());
            }
        }

        LocalDateTime now = LocalDateTime.now();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Goods g : goodsList) {
            int avail = availableMap.getOrDefault(g.getId().toString(), 0);
            Long days = lastChange.containsKey(g.getId())
                    ? Duration.between(lastChange.get(g.getId()), now).toDays()
                    : null;
            String warning = "ok";
            if (days == null) {
                warning = "red"; // 从未动销，最严重
            } else if (days >= 60) {
                warning = "red";
            } else if (days >= 30) {
                warning = "yellow";
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("skuCode", g.getSkuCode());
            row.put("goodsName", g.getName());
            row.put("unit", g.getUnit());
            row.put("safetyStock", nullToZero(g.getSafetyStock()));
            row.put("availableQty", avail);
            row.put("lastChangeDays", days);
            row.put("warning", warning);
            rows.add(row);
        }
        // 从未动销(null)排最前，其余按天数降序
        rows.sort(Comparator.comparing((Map<String, Object> r) -> {
            Long d = (Long) r.get("lastChangeDays");
            return d == null ? Long.MAX_VALUE : d;
        }, Comparator.reverseOrder()));

        return rows.size() > topN ? rows.subList(0, topN) : rows;
    }

    // ==================== 5. 动销率 ====================

    /**
     * 统计窗口内的动销率 = 产生过 OUT 流水的上架 SKU 数 / 上架 SKU 总数。
     *
     * @param days 统计天数（默认 30）
     */
    @Transactional(readOnly = true)
    public Map<String, Object> movingRate(int days) {
        if (days <= 0) {
            days = 30;
        }
        Long tenantId = TenantContext.getRequiredTenantId();
        long totalSku = goodsMapper.selectCount(new LambdaQueryWrapper<Goods>()
                .eq(Goods::getTenantId, tenantId).eq(Goods::getStatus, 1));

        List<InventoryLog> logs = inventoryLogMapper.selectList(new LambdaQueryWrapper<InventoryLog>()
                .eq(InventoryLog::getTenantId, tenantId)
                .eq(InventoryLog::getChangeType, CHANGE_OUT)
                .ge(InventoryLog::getCreateTime, LocalDateTime.now().minusDays(days)));
        long movingSku = logs.stream().map(InventoryLog::getGoodsId)
                .filter(Objects::nonNull).distinct().count();

        double rate = totalSku == 0 ? 0.0 : (movingSku * 100.0) / totalSku;
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("days", days);
        data.put("totalSku", totalSku);
        data.put("movingSku", movingSku);
        data.put("rate", Math.round(rate * 10.0) / 10.0);
        return data;
    }

    // ==================== 6. 低库存预警 ====================

    /**
     * 低库存预警清单（跨仓库聚合：一个仓库 + 一个 SKU 为一行，available &lt; safety 即缺货）。
     * 结构与 Agent get_low_stock_skus 对齐，供大屏表格渲染。
     */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> lowStock() {
        Long tenantId = TenantContext.getRequiredTenantId();
        Map<String, Integer> availableMap = buildAvailableMap(tenantId, null);

        List<Goods> goodsList = goodsMapper.selectList(new LambdaQueryWrapper<Goods>()
                .eq(Goods::getTenantId, tenantId).eq(Goods::getStatus, 1));
        List<Warehouse> warehouses = warehouseMapper.selectList(new LambdaQueryWrapper<Warehouse>()
                .eq(Warehouse::getTenantId, tenantId).orderByAsc(Warehouse::getId));

        List<Map<String, Object>> rows = new ArrayList<>();
        for (Warehouse w : warehouses) {
            for (Goods g : goodsList) {
                int safety = nullToZero(g.getSafetyStock());
                int available = availableMap.getOrDefault(w.getId() + ":" + g.getId(), 0);
                if (available >= safety) {
                    continue;
                }
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("warehouseId", w.getId());
                row.put("warehouseCode", w.getWarehouseCode());
                row.put("warehouseName", w.getName());
                row.put("skuCode", g.getSkuCode());
                row.put("goodsName", g.getName());
                row.put("unit", g.getUnit());
                row.put("availableQty", available);
                row.put("safetyStock", safety);
                row.put("shortageQuantity", safety - available);
                rows.add(row);
                if (rows.size() >= 100) {
                    break;
                }
            }
            if (rows.size() >= 100) {
                break;
            }
        }
        return rows;
    }

    // ==================== 内部工具 ====================

    /**
     * 构建 仓库:商品 -> 可用量 的聚合 Map（可用量 = Σ(quantity - frozen)）。
     * 若指定 warehouseId 则只统计该仓库。
     */
    private Map<String, Integer> buildAvailableMap(Long tenantId, Long warehouseId) {
        List<Inventory> invs = inventoryMapper.selectList(new LambdaQueryWrapper<Inventory>()
                .eq(Inventory::getTenantId, tenantId)
                .eq(warehouseId != null, Inventory::getWarehouseId, warehouseId));
        Map<String, Integer> map = new LinkedHashMap<>();
        for (Inventory inv : invs) {
            String key = inv.getWarehouseId() + ":" + inv.getGoodsId();
            int avail = nullToZero(inv.getQuantity()) - nullToZero(inv.getFrozenQuantity());
            map.merge(key, avail, Integer::sum);
        }
        return map;
    }

    /** 统计缺货条目数（available &lt; safety） */
    private int countLowStock(Long tenantId, Map<String, Integer> availableMap) {
        List<Goods> goodsList = goodsMapper.selectList(new LambdaQueryWrapper<Goods>()
                .eq(Goods::getTenantId, tenantId).eq(Goods::getStatus, 1));
        List<Warehouse> warehouses = warehouseMapper.selectList(new LambdaQueryWrapper<Warehouse>()
                .eq(Warehouse::getTenantId, tenantId));
        int count = 0;
        for (Warehouse w : warehouses) {
            for (Goods g : goodsList) {
                int safety = nullToZero(g.getSafetyStock());
                int available = availableMap.getOrDefault(w.getId() + ":" + g.getId(), 0);
                if (available < safety) {
                    count++;
                }
            }
        }
        return count;
    }

    private int nullToZero(Integer v) {
        return v == null ? 0 : v;
    }
}
