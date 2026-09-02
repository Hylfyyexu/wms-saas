package com.wms.agent;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wms.common.BizException;
import com.wms.dto.StockInItemReq;
import com.wms.dto.StockInSaveReq;
import com.wms.dto.StockOutItemReq;
import com.wms.dto.StockOutSaveReq;
import com.wms.entity.Goods;
import com.wms.entity.Inventory;
import com.wms.entity.InventoryLog;
import com.wms.entity.Location;
import com.wms.entity.StockIn;
import com.wms.entity.Warehouse;
import com.wms.entity.WmsOrder;
import com.wms.mapper.GoodsMapper;
import com.wms.mapper.InventoryLogMapper;
import com.wms.mapper.InventoryMapper;
import com.wms.mapper.LocationMapper;
import com.wms.mapper.WarehouseMapper;
import com.wms.mapper.WmsOrderMapper;
import com.wms.service.StatisticsService;
import com.wms.service.StockInService;
import com.wms.service.StockOutService;
import com.wms.tenant.TenantContext;
import com.wms.util.CurrentUserUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.stream.Collectors;
import java.util.Map;

/**
 * 工具执行器（全局开发文档 §7.1 / §7.5）
 *
 * <p>当大模型发起 tool_calls 时，本类按工具名路由执行真实业务，返回 JSON 字符串给模型。
 * <b>关键约束：</b>agent 包只通过这里调用业务 Service / Mapper，绝不直接操作数据库写逻辑
 * ——所有写操作（建入库/出库单）走既有 Service，保证业务规则（状态机、D-001 唯一扣减）不被绕过。
 *
 * <p><b>租户隔离（§7.5 防坑）：</b><br>
 * 每次执行都从 {@link TenantContext} 拿当前租户，所有查询都带 tenant_id，防止 Agent 跨租户查数据。
 * 查不到实体时返回友好中文提示（而非抛异常），让大模型能组织成"找不到XX"的回复。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ToolExecutor {

    private final WarehouseMapper warehouseMapper;
    private final LocationMapper locationMapper;
    private final GoodsMapper goodsMapper;
    private final InventoryMapper inventoryMapper;
    private final InventoryLogMapper inventoryLogMapper;
    private final StockInService stockInService;
    private final StockOutService stockOutService;
    private final StatisticsService statisticsService;
    private final WmsOrderMapper wmsOrderMapper;
    private final ObjectMapper objectMapper;

    /**
     * 执行一个工具调用。
     *
     * @param toolName  工具名
     * @param arguments 模型传来的参数 JSON 字符串，如 {"warehouseCode":"WH001","skuCode":"SKU001"}
     * @return 执行结果（JSON 字符串），供回喂给大模型
     */
    public String execute(String toolName, String arguments) {
        try {
            JsonNode args = objectMapper.readTree(arguments == null ? "{}" : arguments);
            switch (toolName) {
                case "query_inventory":
                    return queryInventory(args);
                case "query_goods":
                    return queryGoods(args);
                case "query_inventory_log":
                    return queryInventoryLog(args);
                case "query_stock_in":
                    return queryStockIn(args);
                case "query_stock_out":
                    return queryStockOut(args);
                case "create_stock_in":
                    return createStockIn(args);
                case "create_stock_out":
                    return createStockOut(args);
                case "get_low_stock_skus":
                    return getLowStockSkus(args);
                // ===== STEP-19 Agent 增强 =====
                case "generate_bi_report":
                    return generateBiReport(args);
                case "forecast_sales":
                    return forecastSales(args);
                case "search_knowledge":
                    return searchKnowledge(args);
                default:
                    return ok("未知工具: " + toolName);
            }
        } catch (BizException e) {
            log.warn("工具 {} 执行业务失败: {}", toolName, e.getMessage());
            return ok("操作失败：" + e.getMessage());
        } catch (Exception e) {
            log.error("工具 {} 执行异常", toolName, e);
            return ok("操作失败：系统繁忙，请稍后再试");
        }
    }

    // ==================== 工具实现 ====================

    /** 查询库存：按仓库编码 + SKU 编码，汇总该仓库下所有库位的库存 */
    private String queryInventory(JsonNode args) {
        Long tenantId = TenantContext.getRequiredTenantId();
        String warehouseCode = text(args, "warehouseCode");
        String skuCode = text(args, "skuCode");
        if (warehouseCode == null || skuCode == null) {
            return ok("参数不完整：需要 warehouseCode 和 skuCode");
        }
        Warehouse wh = warehouseMapper.selectOne(new LambdaQueryWrapper<Warehouse>()
                .eq(Warehouse::getTenantId, tenantId).eq(Warehouse::getWarehouseCode, warehouseCode));
        if (wh == null) {
            return ok("仓库 " + warehouseCode + " 不存在");
        }
        Goods goods = goodsMapper.selectOne(new LambdaQueryWrapper<Goods>()
                .eq(Goods::getTenantId, tenantId).eq(Goods::getSkuCode, skuCode));
        if (goods == null) {
            return ok("商品 " + skuCode + " 不存在");
        }

        List<Inventory> list = inventoryMapper.selectList(new LambdaQueryWrapper<Inventory>()
                .eq(Inventory::getTenantId, tenantId)
                .eq(Inventory::getWarehouseId, wh.getId())
                .eq(Inventory::getGoodsId, goods.getId()));
        int totalQty = 0, totalFrozen = 0;
        List<Map<String, Object>> locations = new ArrayList<>();
        for (Inventory inv : list) {
            totalQty += inv.getQuantity();
            totalFrozen += inv.getFrozenQuantity();
            Location loc = locationMapper.selectById(inv.getLocationId());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("locationCode", loc == null ? String.valueOf(inv.getLocationId()) : loc.getLocationCode());
            m.put("quantity", inv.getQuantity());
            m.put("frozenQuantity", inv.getFrozenQuantity());
            locations.add(m);
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("warehouseCode", warehouseCode);
        data.put("skuCode", skuCode);
        data.put("goodsName", goods.getName());
        data.put("totalQuantity", totalQty);
        data.put("totalFrozen", totalFrozen);
        data.put("availableQuantity", totalQty - totalFrozen);
        data.put("safetyStock", goods.getSafetyStock());
        data.put("locations", locations);
        return ok(data);
    }

    /** 查询商品/安全库存 */
    private String queryGoods(JsonNode args) {
        Long tenantId = TenantContext.getRequiredTenantId();
        String skuCode = text(args, "skuCode");
        if (skuCode == null) {
            return ok("参数不完整：需要 skuCode");
        }
        Goods goods = goodsMapper.selectOne(new LambdaQueryWrapper<Goods>()
                .eq(Goods::getTenantId, tenantId).eq(Goods::getSkuCode, skuCode));
        if (goods == null) {
            return ok("商品 " + skuCode + " 不存在");
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("skuCode", goods.getSkuCode());
        data.put("name", goods.getName());
        data.put("safetyStock", goods.getSafetyStock());
        data.put("unit", goods.getUnit());
        data.put("status", goods.getStatus());
        return ok(data);
    }

    /** 查入库单 */
    private String queryStockIn(JsonNode args) {
        String inNo = text(args, "inNo");
        Integer status = args.has("status") && !args.get("status").isNull() ? args.get("status").asInt() : null;
        // 通过既有 Service 分页查询，复用租户隔离
        var page = stockInService.page(1, 20, inNo, null, status);
        return ok(page);
    }

    /** D-013：查库存流水（滞销分析/盘点建议/异常告警的基础数据） */
    private String queryInventoryLog(JsonNode args) {
        Long tenantId = TenantContext.getRequiredTenantId();
        String skuCode = text(args, "skuCode");
        String warehouseCode = text(args, "warehouseCode");
        String changeType = text(args, "changeType");
        int days = args.has("days") && !args.get("days").isNull() ? args.get("days").asInt() : 30;
        if (days <= 0) {
            days = 30;
        }

        // 编码 → ID（可选过滤）
        Long goodsId = null;
        if (StringUtils.hasText(skuCode)) {
            Goods g = goodsMapper.selectOne(new LambdaQueryWrapper<Goods>()
                    .eq(Goods::getTenantId, tenantId).eq(Goods::getSkuCode, skuCode));
            if (g == null) {
                return ok("商品 " + skuCode + " 不存在");
            }
            goodsId = g.getId();
        }
        Long warehouseId = null;
        if (StringUtils.hasText(warehouseCode)) {
            Warehouse w = warehouseMapper.selectOne(new LambdaQueryWrapper<Warehouse>()
                    .eq(Warehouse::getTenantId, tenantId).eq(Warehouse::getWarehouseCode, warehouseCode));
            if (w == null) {
                return ok("仓库 " + warehouseCode + " 不存在");
            }
            warehouseId = w.getId();
        }

        LambdaQueryWrapper<InventoryLog> wrapper = new LambdaQueryWrapper<InventoryLog>()
                .eq(goodsId != null, InventoryLog::getGoodsId, goodsId)
                .eq(warehouseId != null, InventoryLog::getWarehouseId, warehouseId)
                .eq(StringUtils.hasText(changeType), InventoryLog::getChangeType, changeType)
                .ge(InventoryLog::getCreateTime, LocalDateTime.now().minusDays(days))
                .orderByDesc(InventoryLog::getCreateTime);
        List<InventoryLog> logs = inventoryLogMapper.selectList(wrapper);
        // 限制返回条数，防止消息过长
        if (logs.size() > 50) {
            logs = logs.subList(0, 50);
        }

        List<Map<String, Object>> items = new ArrayList<>();
        for (InventoryLog lg : logs) {
            Map<String, Object> m = new LinkedHashMap<>();
            Goods g = lg.getGoodsId() != null ? goodsMapper.selectById(lg.getGoodsId()) : null;
            Warehouse w = lg.getWarehouseId() != null ? warehouseMapper.selectById(lg.getWarehouseId()) : null;
            Location l = lg.getLocationId() != null ? locationMapper.selectById(lg.getLocationId()) : null;
            m.put("id", lg.getId());
            m.put("skuCode", g != null ? g.getSkuCode() : lg.getGoodsId());
            m.put("goodsName", g != null ? g.getName() : null);
            m.put("warehouseCode", w != null ? w.getWarehouseCode() : lg.getWarehouseId());
            m.put("locationCode", l != null ? l.getLocationCode() : null);
            m.put("changeType", lg.getChangeType());
            m.put("changeQty", lg.getChangeQty());
            m.put("beforeQty", lg.getBeforeQty());
            m.put("afterQty", lg.getAfterQty());
            m.put("refNo", lg.getRefNo());
            m.put("createTime", lg.getCreateTime() == null ? null : lg.getCreateTime().toString());
            items.add(m);
        }
        // 结构恒定：无论有无数据都返回 logs 数组，方便大模型稳定解析
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("rangeDays", days);
        data.put("count", items.size());

        // 【D-014 滞销判定】指定 SKU 时附送"距最近一次动销的天数"，
        // 让大模型不必自己算日期即可按阈值判断：连续30天无流水=黄、60天=红。
        if (goodsId != null) {
            var lastPage = inventoryLogMapper.selectPage(new Page<>(1, 1),
                    new LambdaQueryWrapper<InventoryLog>()
                            .eq(InventoryLog::getGoodsId, goodsId)
                            .orderByDesc(InventoryLog::getCreateTime));
            if (lastPage.getRecords().isEmpty()) {
                data.put("daysSinceLastChange", null); // 从未动销（最严重的滞销信号）
                data.put("slowMovingHint", "该商品从未产生库存流水，属极端滞销，建议清仓或下架");
            } else {
                long d = java.time.Duration.between(
                        lastPage.getRecords().get(0).getCreateTime(), LocalDateTime.now()).toDays();
                data.put("daysSinceLastChange", d);
                if (d >= 60) {
                    data.put("slowMovingHint", "红色预警：连续 " + d + " 天无动销，建议清仓/下架");
                } else if (d >= 30) {
                    data.put("slowMovingHint", "黄色预警：连续 " + d + " 天无动销，建议促销/调价");
                }
            }
        }
        if (items.isEmpty()) {
            data.put("message", "最近 " + days + " 天无库存流水（该商品可能已长期无出入库，可据此判断滞销）");
        }
        data.put("logs", items);
        return ok(data);
    }

    /** D-013：查出库单（与 query_stock_in 对称） */
    private String queryStockOut(JsonNode args) {
        String outNo = text(args, "outNo");
        String type = text(args, "type");
        Integer status = args.has("status") && !args.get("status").isNull() ? args.get("status").asInt() : null;
        // 复用既有 Service 分页查询（租户隔离由拦截器完成）
        var page = stockOutService.page(1, 20, outNo, type, status);
        return ok(page);
    }

    /** D-013：低库存 SKU 清单（跨库位聚合：一个仓库 + 一个 SKU 为一行） */
    private String getLowStockSkus(JsonNode args) {
        Long tenantId = TenantContext.getRequiredTenantId();
        String warehouseCode = text(args, "warehouseCode");

        // 目标仓库（可选；不传则覆盖该租户全部仓库）
        Long warehouseId = null;
        if (StringUtils.hasText(warehouseCode)) {
            Warehouse w = warehouseMapper.selectOne(new LambdaQueryWrapper<Warehouse>()
                    .eq(Warehouse::getTenantId, tenantId).eq(Warehouse::getWarehouseCode, warehouseCode));
            if (w == null) {
                return ok("仓库 " + warehouseCode + " 不存在");
            }
            warehouseId = w.getId();
        }

        // 上架商品 + 该租户全部库存（拦截器自动拼 tenant_id），内存聚合 available = Σ(quantity - frozen)
        List<Goods> goodsList = goodsMapper.selectList(new LambdaQueryWrapper<Goods>()
                .eq(Goods::getTenantId, tenantId).eq(Goods::getStatus, 1));
        List<Inventory> invs = inventoryMapper.selectList(new LambdaQueryWrapper<Inventory>()
                .eq(warehouseId != null, Inventory::getWarehouseId, warehouseId));

        Map<String, Integer> availableMap = new HashMap<>(); // key: warehouseId:goodsId
        Map<String, Integer> quantityMap = new HashMap<>();
        Map<String, Integer> frozenMap = new HashMap<>();
        for (Inventory inv : invs) {
            String key = inv.getWarehouseId() + ":" + inv.getGoodsId();
            availableMap.merge(key, inv.getQuantity() - inv.getFrozenQuantity(), Integer::sum);
            quantityMap.merge(key, inv.getQuantity(), Integer::sum);
            frozenMap.merge(key, inv.getFrozenQuantity(), Integer::sum);
        }

        // 仓库列表（确定输出顺序与名称）
        List<Warehouse> warehouses = warehouseMapper.selectList(new LambdaQueryWrapper<Warehouse>()
                .eq(Warehouse::getTenantId, tenantId)
                .eq(warehouseId != null, Warehouse::getId, warehouseId)
                .orderByAsc(Warehouse::getId));

        List<Map<String, Object>> rows = new ArrayList<>();
        for (Warehouse w : warehouses) {
            for (Goods g : goodsList) {
                int safety = g.getSafetyStock() == null ? 0 : g.getSafetyStock();
                String key = w.getId() + ":" + g.getId();
                int available = availableMap.getOrDefault(key, 0);
                if (available >= safety) {
                    continue; // 不缺货
                }
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("warehouseCode", w.getWarehouseCode());
                row.put("warehouseName", w.getName());
                row.put("skuCode", g.getSkuCode());
                row.put("goodsName", g.getName());
                row.put("unit", g.getUnit());
                row.put("quantity", quantityMap.getOrDefault(key, 0));
                row.put("frozenQuantity", frozenMap.getOrDefault(key, 0));
                row.put("availableQuantity", available);
                row.put("safetyStock", safety);
                row.put("shortageQuantity", safety - available);
                rows.add(row);
                if (rows.size() >= 50) {
                    break; // 防消息过长
                }
            }
            if (rows.size() >= 50) {
                break;
            }
        }
        // 结构恒定：无论有无缺货都返回 lowStockSkus 数组，方便大模型稳定解析
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("count", rows.size());
        if (rows.isEmpty()) {
            data.put("message", "当前无低库存商品，库存水位健康");
        }
        data.put("lowStockSkus", rows);
        return ok(data);
    }

    /** 创建入库单（草稿） */
    private String createStockIn(JsonNode args) {
        Long tenantId = TenantContext.getRequiredTenantId();
        String warehouseCode = text(args, "warehouseCode");
        String source = text(args, "source") == null ? "PURCHASE" : text(args, "source");
        JsonNode itemsNode = args.path("items");
        if (warehouseCode == null || !itemsNode.isArray() || itemsNode.isEmpty()) {
            return ok("参数不完整：需要 warehouseCode 和 items[{skuCode,quantity}]");
        }
        Warehouse wh = warehouseMapper.selectOne(new LambdaQueryWrapper<Warehouse>()
                .eq(Warehouse::getTenantId, tenantId).eq(Warehouse::getWarehouseCode, warehouseCode));
        if (wh == null) {
            return ok("仓库 " + warehouseCode + " 不存在");
        }

        StockInSaveReq req = new StockInSaveReq();
        req.setWarehouseId(wh.getId());
        req.setSource(source);
        req.setRemark("AI-Agent 生成");
        List<StockInItemReq> items = new ArrayList<>();
        for (JsonNode it : itemsNode) {
            String skuCode = text(it, "skuCode");
            int qty = it.has("quantity") ? it.get("quantity").asInt() : 0;
            if (skuCode == null || qty <= 0) {
                continue;
            }
            Goods goods = goodsMapper.selectOne(new LambdaQueryWrapper<Goods>()
                    .eq(Goods::getTenantId, tenantId).eq(Goods::getSkuCode, skuCode));
            if (goods == null) {
                return ok("商品 " + skuCode + " 不存在，无法生成入库单");
            }
            StockInItemReq item = new StockInItemReq();
            item.setGoodsId(goods.getId());
            item.setQuantity(qty);
            items.add(item);
        }
        if (items.isEmpty()) {
            return ok("明细为空，无法生成入库单");
        }
        req.setItems(items);
        Long id = stockInService.create(req, currentUserId());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("stockInId", id);
        data.put("message", "入库单草稿已生成");
        return ok(data);
    }

    /** 创建出库单（草稿） */
    private String createStockOut(JsonNode args) {
        Long tenantId = TenantContext.getRequiredTenantId();
        String warehouseCode = text(args, "warehouseCode");
        String type = text(args, "type") == null ? "SALES" : text(args, "type");
        JsonNode itemsNode = args.path("items");
        if (warehouseCode == null || !itemsNode.isArray() || itemsNode.isEmpty()) {
            return ok("参数不完整：需要 warehouseCode 和 items[{skuCode,quantity}]");
        }
        Warehouse wh = warehouseMapper.selectOne(new LambdaQueryWrapper<Warehouse>()
                .eq(Warehouse::getTenantId, tenantId).eq(Warehouse::getWarehouseCode, warehouseCode));
        if (wh == null) {
            return ok("仓库 " + warehouseCode + " 不存在");
        }

        StockOutSaveReq req = new StockOutSaveReq();
        req.setWarehouseId(wh.getId());
        req.setType(type);
        req.setRemark("AI-Agent 生成");
        List<StockOutItemReq> items = new ArrayList<>();
        for (JsonNode it : itemsNode) {
            String skuCode = text(it, "skuCode");
            int qty = it.has("quantity") ? it.get("quantity").asInt() : 0;
            if (skuCode == null || qty <= 0) {
                continue;
            }
            Goods goods = goodsMapper.selectOne(new LambdaQueryWrapper<Goods>()
                    .eq(Goods::getTenantId, tenantId).eq(Goods::getSkuCode, skuCode));
            if (goods == null) {
                return ok("商品 " + skuCode + " 不存在，无法生成出库单");
            }
            StockOutItemReq item = new StockOutItemReq();
            item.setGoodsId(goods.getId());
            item.setQuantity(qty);
            items.add(item);
        }
        if (items.isEmpty()) {
            return ok("明细为空，无法生成出库单");
        }
        req.setItems(items);
        Long id = stockOutService.create(req, currentUserId());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("stockOutId", id);
        data.put("message", "出库单草稿已生成");
        return ok(data);
    }

    // ==================== STEP-19 Agent 增强工具 ====================

    /**
     * STEP-19 · 报表自然语言生成：复用 StatisticsService 的 6 个聚合，
     * 产出结构化「库存健康度 + 补货/滞销建议」，供大模型直接转述成中文报告。
     */
    private String generateBiReport(JsonNode args) {
        Long tenantId = TenantContext.getRequiredTenantId();
        Map<String, Object> ov = statisticsService.overview();
        List<Map<String, Object>> ws = statisticsService.warehouseStock();
        List<Map<String, Object>> slow = statisticsService.slowMoving(10);
        Map<String, Object> mr = statisticsService.movingRate(30);
        List<Map<String, Object>> ls = statisticsService.lowStock();

        // 补货建议：缺货量最大的前 3 条
        List<Map<String, Object>> topShort = ls.stream()
                .sorted((a, b) -> num(b.get("shortageQuantity")) - num(a.get("shortageQuantity")))
                .limit(3).collect(Collectors.toList());
        // 滞销预警：warning=red 的前 3 条
        List<Map<String, Object>> redSlow = slow.stream()
                .filter(r -> "red".equals(r.get("warning"))).limit(3).collect(Collectors.toList());

        List<Map<String, Object>> suggestions = new ArrayList<>();
        for (Map<String, Object> r : topShort) {
            suggestions.add(Map.of("type", "补货", "priority", "高",
                    "text", String.format("%s 的 %s 缺货 %d 件（安全库存 %d），建议尽快补货入库",
                            r.get("warehouseName"), r.get("goodsName"), num(r.get("shortageQuantity")), num(r.get("safetyStock")))));
        }
        for (Map<String, Object> r : redSlow) {
            String days = r.get("lastChangeDays") == null ? "从未动销" : (r.get("lastChangeDays") + "天");
            suggestions.add(Map.of("type", "滞销预警", "priority", "中",
                    "text", String.format("%s 已 %s 无动销，建议清仓/下架或促销", r.get("goodsName"), days)));
        }
        double rate = ((Number) mr.get("rate")).doubleValue();
        String healthText = rate >= 60 ? "库存周转健康" : rate >= 30 ? "周转一般，可优化" : "周转偏慢，需提振销售";
        suggestions.add(Map.of("type", "动销率", "priority", "低",
                "text", String.format("近30天动销率 %.1f%%（动销 %d / 上架 %d SKU），%s",
                        rate, num(mr.get("movingSku")), num(mr.get("totalSku")), healthText)));

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("kpis", ov);
        data.put("warehouseStock", ws);
        data.put("slowMovingTop", slow.stream().limit(5).collect(Collectors.toList()));
        data.put("movingRate", mr);
        data.put("lowStockTop", topShort);
        data.put("suggestions", suggestions);
        return ok(data);
    }

    /**
     * STEP-19 · 销量预测：从 inventory_log 的 OUT 流水按 SKU 做轻量时序。
     * 预测 = 历史日均 × 7；趋势 = 近7天日均 vs 前序同期日均（up/down/flat）。
     */
    private String forecastSales(JsonNode args) {
        Long tenantId = TenantContext.getRequiredTenantId();
        int days = args.has("days") && !args.get("days").isNull() ? args.get("days").asInt() : 30;
        int topN = args.has("topN") && !args.get("topN").isNull() ? args.get("topN").asInt() : 10;
        if (days <= 0) days = 30;
        if (topN <= 0) topN = 10;

        List<InventoryLog> logs = inventoryLogMapper.selectList(new LambdaQueryWrapper<InventoryLog>()
                .eq(InventoryLog::getTenantId, tenantId)
                .eq(InventoryLog::getChangeType, "OUT")
                .ge(InventoryLog::getCreateTime, LocalDateTime.now().minusDays(days)));

        // 按商品聚合：每日出库量 + 总出库
        Map<Long, Map<LocalDate, Integer>> byGoods = new LinkedHashMap<>();
        Map<Long, Integer> totalOut = new LinkedHashMap<>();
        for (InventoryLog lg : logs) {
            if (lg.getGoodsId() == null || lg.getCreateTime() == null) continue;
            LocalDate d = lg.getCreateTime().toLocalDate();
            int q = Math.abs(nullToZero(lg.getChangeQty()));
            byGoods.computeIfAbsent(lg.getGoodsId(), k -> new LinkedHashMap<>()).merge(d, q, Integer::sum);
            totalOut.merge(lg.getGoodsId(), q, Integer::sum);
        }

        Map<Long, Goods> goodsMap = goodsMapper.selectList(new LambdaQueryWrapper<Goods>().eq(Goods::getTenantId, tenantId))
                .stream().collect(Collectors.toMap(Goods::getId, g -> g));

        LocalDate today = LocalDate.now();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map.Entry<Long, Integer> e : totalOut.entrySet()) {
            Goods g = goodsMap.get(e.getKey());
            if (g == null) continue;
            Map<LocalDate, Integer> series = byGoods.get(e.getKey());
            double avgDaily = e.getValue() * 1.0 / days;
            double recent = avgOf(series, today.minusDays(6), today);
            double prev = avgOf(series, today.minusDays(days - 1), today.minusDays(7));
            String trend = "flat";
            if (recent > prev * 1.1) trend = "up";
            else if (recent < prev * 0.9) trend = "down";
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("skuCode", g.getSkuCode());
            row.put("goodsName", g.getName());
            row.put("totalOut", e.getValue());
            row.put("avgDailyOut", Math.round(avgDaily * 10.0) / 10.0);
            row.put("predictedNext7", (int) Math.round(avgDaily * 7));
            row.put("trend", trend);
            rows.add(row);
        }
        rows.sort((a, b) -> num(b.get("totalOut")) - num(a.get("totalOut")));
        if (rows.size() > topN) rows = rows.subList(0, topN);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("days", days);
        data.put("forecastWindowDays", 7);
        data.put("method", "历史日均 × 7（近7天日均 vs 前序同期日均判趋势）");
        data.put("items", rows);
        return ok(data);
    }

    /**
     * STEP-19 · RAG 客服轻量检索：按关键词检索商品/订单，作为大模型回答的 grounding 上下文。
     * 不走向量库，直接用 DB LIKE（租户隔离由拦截器自动处理）。
     */
    private String searchKnowledge(JsonNode args) {
        Long tenantId = TenantContext.getRequiredTenantId();
        String kw = text(args, "keyword");
        if (kw == null || kw.isBlank()) {
            return ok("参数不完整：需要 keyword");
        }
        List<Goods> goods = goodsMapper.selectList(new LambdaQueryWrapper<Goods>()
                .eq(Goods::getTenantId, tenantId)
                .and(g -> g.like(Goods::getName, kw).or().like(Goods::getSkuCode, kw)));
        List<WmsOrder> orders = wmsOrderMapper.selectList(new LambdaQueryWrapper<WmsOrder>()
                .eq(WmsOrder::getTenantId, tenantId)
                .and(g -> g.like(WmsOrder::getBuyerName, kw).or().like(WmsOrder::getOrderNo, kw)
                        .or().like(WmsOrder::getAddress, kw).or().like(WmsOrder::getRemark, kw)));

        List<Map<String, Object>> gList = new ArrayList<>();
        for (Goods g : goods) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("skuCode", g.getSkuCode());
            m.put("name", g.getName());
            m.put("safetyStock", nullToZero(g.getSafetyStock()));
            m.put("status", g.getStatus());
            gList.add(m);
        }
        List<Map<String, Object>> oList = new ArrayList<>();
        for (WmsOrder o : orders.stream().limit(20).collect(Collectors.toList())) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("orderNo", o.getOrderNo());
            m.put("buyerName", o.getBuyerName());
            m.put("status", o.getStatus());
            m.put("platform", o.getPlatform());
            oList.add(m);
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("keyword", kw);
        data.put("goodsCount", gList.size());
        data.put("orderCount", oList.size());
        data.put("goods", gList);
        data.put("orders", oList);
        return ok(data);
    }

    /** 区间日均出库量（含区间内无流水的 0 天） */
    private double avgOf(Map<LocalDate, Integer> series, LocalDate from, LocalDate to) {
        if (from.isAfter(to)) return 0;
        long span = to.toEpochDay() - from.toEpochDay() + 1;
        int sum = 0;
        for (long i = 0; i < span; i++) {
            sum += series.getOrDefault(from.plusDays(i), 0);
        }
        return sum * 1.0 / span;
    }

    private int num(Object v) {
        return v == null ? 0 : ((Number) v).intValue();
    }

    // ==================== 工具方法 ====================

    private String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        return v == null || v.isNull() ? null : v.asText();
    }

    private Long currentUserId() {
        // 优先取 JWT 真实用户 ID（JwtFilter 已放进 SecurityContext details）；
        // 无安全上下文（内部任务/测试）时回退为租户 ID 占位。
        Long userId = CurrentUserUtil.getUserId();
        if (userId != null) {
            return userId;
        }
        return TenantContext.getRequiredTenantId();
    }

    private String ok(Object data) {
        try {
            return objectMapper.writeValueAsString(Map.of("success", true, "data", data));
        } catch (Exception e) {
            return "{\"success\":true,\"data\":null}";
        }
    }

    private int nullToZero(Integer v) {
        return v == null ? 0 : v;
    }
}