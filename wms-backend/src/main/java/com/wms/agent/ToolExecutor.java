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

    /** 批量查询分片大小（W4） */
    private static final int BATCH_SIZE = 500;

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
    /** W1：参数校验器（与发给模型的 schema 同源） */
    private final ToolArgValidator argValidator;
    /** W1：写操作二次确认闸门 */
    private final PendingConfirmService pendingConfirmService;
    /** W1：工具定义（判断读写属性） */
    private final ToolRegistry toolRegistry;

    /**
     * 执行一个工具调用（带参数校验 + 写操作确认闸门）。
     *
     * <p><b>执行顺序（W1 引入）：</b>
     * <ol>
     *   <li><b>参数校验</b>：用工具的 JSON Schema 校验模型传来的参数。
     *       不通过则**不执行**，把具体错误（如「quantity 必须 ≥ 1（当前 -5）」）返回给模型，
     *       让它自行纠正后重试；</li>
     *   <li><b>读写分流</b>：读工具直接执行；写工具**不落库**，
     *       登记为待确认操作并返回预览 + 一次性令牌，等用户在界面确认；</li>
     *   <li>读工具按既有逻辑执行。</li>
     * </ol>
     *
     * @param toolName  工具名
     * @param arguments 模型传来的参数 JSON 字符串
     * @return 执行结果（JSON 字符串），供回喂给大模型
     */
    public String execute(String toolName, String arguments) {
        return execute(toolName, arguments, null);
    }

    /**
     * 执行一个工具调用。
     *
     * @param sessionId 会话 ID，写操作的待确认记录会带上它，便于前端关联
     */
    public String execute(String toolName, String arguments, String sessionId) {
        try {
            JsonNode args = objectMapper.readTree(arguments == null ? "{}" : arguments);

            // ---------- 第一步：参数校验（W1）----------
            ToolDefinition def = toolRegistry.getDefinitions().get(toolName);
            if (def != null) {
                ToolArgValidator.Result vr = argValidator.validate(def, args);
                if (!vr.valid()) {
                    // 不执行，把错误回灌给模型纠正；标记 invalidArgs 便于调用方识别
                    log.info("[agent] 工具 {} 参数非法，已拦截并回灌模型: {}", toolName, vr.message());
                    Map<String, Object> payload = new LinkedHashMap<>();
                    payload.put("invalidArgs", true);
                    payload.put("toolName", toolName);
                    payload.put("errors", vr.errors());
                    payload.put("hint", "请修正上述参数后重新调用该工具，不要重复提交同样的参数");
                    return ok(payload);
                }
            }

            // ---------- 第二步：写操作走确认闸门（W1）----------
            if (def != null && def.isWriteOperation()) {
                String preview = buildPreview(toolName, args);
                PendingConfirmService.PendingAction pending = pendingConfirmService.register(
                        sessionId == null ? "" : sessionId, toolName,
                        objectMapper.writeValueAsString(args), preview);
                log.info("[agent] 工具 {} 为写操作，已挂起等待用户确认 token={}", toolName, pending.getToken());

                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("pendingConfirm", true);
                payload.put("confirmToken", pending.getToken());
                payload.put("toolName", toolName);
                payload.put("preview", preview);
                payload.put("expiresInSeconds", 300);
                payload.put("message", "该操作会修改库存数据，已生成待确认预览，需用户在界面上确认后才会执行。"
                        + "请把操作预览转述给用户并请他确认，不要声称操作已完成。");
                return ok(payload);
            }

            // ---------- 第三步：读工具直接执行 ----------
            return dispatch(toolName, args);
        } catch (BizException e) {
            log.warn("工具 {} 执行业务失败: {}", toolName, e.getMessage());
            return ok("操作失败：" + e.getMessage());
        } catch (Exception e) {
            log.error("工具 {} 执行异常", toolName, e);
            return ok("操作失败：系统繁忙，请稍后再试");
        }
    }

    /**
     * 用户确认后真正执行写操作。
     *
     * <p>由 {@code /api/agent/confirm} 接口调用。令牌已在 {@link PendingConfirmService#consume}
     * 中做一次性消费与归属校验，这里直接路由到写入逻辑。
     *
     * @param toolName  原工具名
     * @param arguments 原参数 JSON（来自待确认记录，未被前端修改）
     */
    public String executeConfirmed(String toolName, String arguments) {
        try {
            JsonNode args = objectMapper.readTree(arguments == null ? "{}" : arguments);
            String result = dispatch(toolName, args);
            log.info("[agent-confirm] 写操作已确认执行 tool={}", toolName);
            return result;
        } catch (BizException e) {
            log.warn("[agent-confirm] 确认执行失败 tool={}: {}", toolName, e.getMessage());
            return ok("操作失败：" + e.getMessage());
        } catch (Exception e) {
            log.error("[agent-confirm] 确认执行异常 tool={}", toolName, e);
            return ok("操作失败：系统繁忙，请稍后再试");
        }
    }

    /** 工具路由（读写共用的分发逻辑） */
    private String dispatch(String toolName, JsonNode args) {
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
    }

    /**
     * 生成给用户看的操作预览（W1）。
     *
     * <p>预览必须包含**对象 + 数量 + 仓库** —— 否则用户看着"确认"按钮也不知道自己确认了什么。
     * 商品名尽量解析出来，SKU 编码对普通用户不友好。
     */
    private String buildPreview(String toolName, JsonNode args) {
        Long tenantId = TenantContext.getRequiredTenantId();
        String warehouseCode = text(args, "warehouseCode");
        JsonNode itemsNode = args.path("items");

        String actionText = switch (toolName) {
            case "create_stock_in" -> "创建入库单";
            case "create_stock_out" -> "创建出库单";
            default -> "执行写操作";
        };

        StringBuilder sb = new StringBuilder();
        sb.append("在仓库 ").append(warehouseCode == null ? "(未指定)" : warehouseCode)
          .append(" ").append(actionText);

        if ("create_stock_in".equals(toolName)) {
            String source = text(args, "source");
            sb.append("（来源：").append(sourceLabel(source)).append("）");
        } else if ("create_stock_out".equals(toolName)) {
            String type = text(args, "type");
            sb.append("（类型：").append(typeLabel(type)).append("）");
        }

        if (itemsNode.isArray() && !itemsNode.isEmpty()) {
            sb.append("，共 ").append(itemsNode.size()).append(" 项明细：");
            int shown = 0;
            for (JsonNode it : itemsNode) {
                if (shown >= 10) {
                    sb.append(" 等 ").append(itemsNode.size()).append(" 项");
                    break;
                }
                String sku = text(it, "skuCode");
                int qty = it.has("quantity") ? it.get("quantity").asInt() : 0;
                String name = resolveGoodsName(tenantId, sku);
                if (shown > 0) {
                    sb.append("、");
                }
                sb.append(name == null ? sku : name);
                if (sku != null && name != null) {
                    sb.append("(").append(sku).append(")");
                }
                sb.append(" × ").append(qty);
                shown++;
            }
        }
        return sb.toString();
    }

    /** 按 SKU 解析商品名，用于预览可读性；查不到返回 null（预览退化为显示 SKU） */
    private String resolveGoodsName(Long tenantId, String skuCode) {
        if (skuCode == null) {
            return null;
        }
        Goods g = goodsMapper.selectOne(new LambdaQueryWrapper<Goods>()
                .eq(Goods::getTenantId, tenantId).eq(Goods::getSkuCode, skuCode));
        return g == null ? null : g.getName();
    }

    private String sourceLabel(String source) {
        if (source == null) return "采购入库";
        return switch (source) {
            case "PURCHASE" -> "采购入库";
            case "RETURN" -> "退货入库";
            case "TRANSFER" -> "调拨入库";
            default -> source;
        };
    }

    private String typeLabel(String type) {
        if (type == null) return "销售出库";
        return switch (type) {
            case "SALES" -> "销售出库";
            case "PICK" -> "拣货出库";
            case "DAMAGE" -> "报损出库";
            case "TRANSFER" -> "调拨出库";
            default -> type;
        };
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
        // W4 消除 N+1：一次批量取回所有相关库位，而不是在循环里逐个 selectById
        Map<Long, Location> locationMap = batchLoad(
                locationMapper, list.stream().map(Inventory::getLocationId));

        int totalQty = 0, totalFrozen = 0;
        List<Map<String, Object>> locations = new ArrayList<>();
        for (Inventory inv : list) {
            totalQty += inv.getQuantity();
            totalFrozen += inv.getFrozenQuantity();
            Location loc = locationMap.get(inv.getLocationId());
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

        // W4 消除 N+1：原实现在循环里对每条流水各查商品/仓库/库位（最多 3×50 次查询），
        // 现改为按 ID 批量预取 + 内存组装，固定为 3 次查询。
        Map<Long, Goods> goodsMap2 = batchLoad(goodsMapper, logs.stream().map(InventoryLog::getGoodsId));
        Map<Long, Warehouse> whMap = batchLoad(warehouseMapper, logs.stream().map(InventoryLog::getWarehouseId));
        Map<Long, Location> locMap = batchLoad(locationMapper, logs.stream().map(InventoryLog::getLocationId));

        List<Map<String, Object>> items = new ArrayList<>();
        for (InventoryLog lg : logs) {
            Map<String, Object> m = new LinkedHashMap<>();
            Goods g = goodsMap2.get(lg.getGoodsId());
            Warehouse w = whMap.get(lg.getWarehouseId());
            Location l = locMap.get(lg.getLocationId());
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

    /**
     * 批量按 ID 预取实体（W4 消除 N+1）。
     *
     * <p>要点：过滤 null 与重复 ID；ID 集合为空时**不发起查询**（批量化的关键收益）；
     * 按 {@value #BATCH_SIZE} 分片，避免单次 IN 过长撑爆 SQL 并让索引失效。
     */
    private <T> Map<Long, T> batchLoad(com.baomidou.mybatisplus.core.mapper.BaseMapper<T> mapper,
                                       java.util.stream.Stream<Long> idStream) {
        java.util.Set<Long> ids = idStream
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toSet());
        if (ids.isEmpty()) {
            return Map.of();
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

    /** 用 MyBatis-Plus 的 TableInfo 反射取主键，避免为每个实体类写一遍 */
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
            log.warn("[tool] 提取主键失败 {}", entity.getClass().getSimpleName());
        }
        return null;
    }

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