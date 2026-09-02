package com.wms.agent;

import jakarta.annotation.PostConstruct;
import lombok.Getter;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 工具注册表（全局开发文档 §7.2）
 *
 * <p>集中定义 Agent 可用工具，为每个工具生成 DeepSeek Function-Call 规范的 schema，
 * 注入到大模型请求的 {@code tools} 数组。执行时由 {@link ToolExecutor} 按 name 路由。
 *
 * <p><b>一期 5 个工具：</b>
 * <pre>
 *   query_inventory   查询库存（按仓库+SKU）
 *   query_goods       查询商品/安全库存
 *   query_stock_in    查入库单
 *   create_stock_in   生成入库单
 *   create_stock_out  生成出库单
 * </pre>
 */
@Component
public class ToolRegistry {

    @Getter
    private List<Map<String, Object>> toolSchemas = new ArrayList<>();

    /** 所有工具定义（执行路由用） */
    @Getter
    private Map<String, ToolDefinition> definitions = new LinkedHashMap<>();

    @PostConstruct
    public void init() {
        register(inventoryTool());
        register(goodsTool());
        register(stockInQueryTool());
        register(createStockInTool());
        register(createStockOutTool());
    }

    private void register(ToolDefinition def) {
        definitions.put(def.getName(), def);
        toolSchemas.add(def.toSchema());
    }

    private ToolDefinition inventoryTool() {
        return new ToolDefinition(
                "query_inventory",
                "查询某个仓库下某个商品的当前库存数量（含冻结量）。入参按编码而非ID，方便自然语言对话。",
                List.of(
                        new ToolDefinition.ParamDef("warehouseCode", "仓库编码，如 WH001", "string"),
                        new ToolDefinition.ParamDef("skuCode", "商品SKU编码，如 SKU001", "string")
                ),
                List.of("warehouseCode", "skuCode"));
    }

    private ToolDefinition goodsTool() {
        return new ToolDefinition(
                "query_goods",
                "查询商品基本信息，重点是安全库存（safetyStock），用于判断是否需要补货。",
                List.of(
                        new ToolDefinition.ParamDef("skuCode", "商品SKU编码，如 SKU001", "string")
                ),
                List.of("skuCode"));
    }

    private ToolDefinition stockInQueryTool() {
        return new ToolDefinition(
                "query_stock_in",
                "查询入库单列表，可按入库单号或状态筛选。",
                List.of(
                        new ToolDefinition.ParamDef("inNo", "入库单号，如 IN202609020001，可选", "string"),
                        new ToolDefinition.ParamDef("status", "状态：0草稿 1待审核 2已审核 3已完成，可选", "integer")
                ),
                List.of());
    }

    private ToolDefinition createStockInTool() {
        return new ToolDefinition(
                "create_stock_in",
                "创建一张入库单（草稿）。用于采购入库、补货入库、退货入库。明细 items 每项含 skuCode 和 quantity。",
                List.of(
                        new ToolDefinition.ParamDef("warehouseCode", "目标仓库编码", "string"),
                        new ToolDefinition.ParamDef("source", "入库来源：PURCHASE采购 RETURN退货 TRANSFER调拨，默认PURCHASE", "string"),
                        new ToolDefinition.ParamDef("items", "入库明细数组，每项 {skuCode, quantity}", "array")
                ),
                List.of("warehouseCode", "items"));
    }

    private ToolDefinition createStockOutTool() {
        return new ToolDefinition(
                "create_stock_out",
                "创建一张出库单（草稿）。用于销售出库、报损出库。明细 items 每项含 skuCode 和 quantity。",
                List.of(
                        new ToolDefinition.ParamDef("warehouseCode", "出库仓库编码", "string"),
                        new ToolDefinition.ParamDef("type", "出库类型：SALES销售 PICK拣货 DAMAGE报损 TRANSFER调拨，默认SALES", "string"),
                        new ToolDefinition.ParamDef("items", "出库明细数组，每项 {skuCode, quantity}", "array")
                ),
                List.of("warehouseCode", "items"));
    }
}