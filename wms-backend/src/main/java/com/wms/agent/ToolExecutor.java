package com.wms.agent;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wms.common.BizException;
import com.wms.dto.StockInItemReq;
import com.wms.dto.StockInSaveReq;
import com.wms.dto.StockOutItemReq;
import com.wms.dto.StockOutSaveReq;
import com.wms.entity.Goods;
import com.wms.entity.Inventory;
import com.wms.entity.Location;
import com.wms.entity.StockIn;
import com.wms.entity.Warehouse;
import com.wms.mapper.GoodsMapper;
import com.wms.mapper.InventoryMapper;
import com.wms.mapper.LocationMapper;
import com.wms.mapper.WarehouseMapper;
import com.wms.service.StockInService;
import com.wms.service.StockOutService;
import com.wms.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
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
    private final StockInService stockInService;
    private final StockOutService stockOutService;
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
                case "query_stock_in":
                    return queryStockIn(args);
                case "create_stock_in":
                    return createStockIn(args);
                case "create_stock_out":
                    return createStockOut(args);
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

    // ==================== 工具方法 ====================

    private String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        return v == null || v.isNull() ? null : v.asText();
    }

    private Long currentUserId() {
        // 从 TenantContext 暂无 userId，先取租户管理员占位（一期 Agent 由租户管理员使用）
        // 注：真正的当前用户 ID 在 JWT 里，后续可从 SecurityContext 取；此处用租户 ID 兼容现有调用
        Long tenantId = TenantContext.getRequiredTenantId();
        return tenantId;
    }

    private String ok(Object data) {
        try {
            return objectMapper.writeValueAsString(Map.of("success", true, "data", data));
        } catch (Exception e) {
            return "{\"success\":true,\"data\":null}";
        }
    }
}