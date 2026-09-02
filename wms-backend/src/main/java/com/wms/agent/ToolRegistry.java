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
 * <p><b>一期 8 个工具（D-013）：</b>
 * <pre>
 *   query_inventory     查询库存（按仓库+SKU）
 *   query_goods         查询商品/安全库存
 *   query_inventory_log 查询库存流水（D-013 新增：滞销/盘点/告警分析基础）
 *   query_stock_in      查入库单
 *   query_stock_out     查出库单（D-013 新增）
 *   create_stock_in     生成入库单
 *   create_stock_out    生成出库单
 *   get_low_stock_skus  列出低库存 SKU（D-013 新增：复合查询）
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
        register(inventoryLogTool());
        register(stockInQueryTool());
        register(stockOutQueryTool());
        register(createStockInTool());
        register(createStockOutTool());
        register(lowStockSkusTool());
        // STEP-19 Agent 增强
        register(biReportTool());
        register(forecastSalesTool());
        register(searchKnowledgeTool());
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

    /** D-013：查库存流水（滞销/盘点/告警分析的基础数据） */
    private ToolDefinition inventoryLogTool() {
        return new ToolDefinition(
                "query_inventory_log",
                "查询库存流水（每次出入库/调整的变动记录），可按 SKU、仓库、变动类型和最近天数过滤。用于滞销分析（看多久没出库）、盘点建议（近期无流水）、异常告警（出入库波动）。不传 skuCode/warehouseCode 则查全租户流水。",
                List.of(
                        new ToolDefinition.ParamDef("skuCode", "商品SKU编码，可选", "string"),
                        new ToolDefinition.ParamDef("warehouseCode", "仓库编码，可选", "string"),
                        new ToolDefinition.ParamDef("changeType", "变动类型：IN入库 OUT出库 ADJUST盘点调整 FREEZE冻结 UNFREEZE解冻，可选", "string"),
                        new ToolDefinition.ParamDef("days", "最近N天内的流水，默认30，可选", "integer")
                ),
                List.of());
    }

    /** D-013：查出库单（与 query_stock_in 对称） */
    private ToolDefinition stockOutQueryTool() {
        return new ToolDefinition(
                "query_stock_out",
                "查询出库单列表，可按出库单号、出库类型或状态筛选。",
                List.of(
                        new ToolDefinition.ParamDef("outNo", "出库单号，如 OUT202609020001，可选", "string"),
                        new ToolDefinition.ParamDef("type", "出库类型：SALES销售 PICK拣货 DAMAGE报损 TRANSFER调拨，可选", "string"),
                        new ToolDefinition.ParamDef("status", "状态：0草稿 1待审核 2已审核 3已完成，可选", "integer")
                ),
                List.of());
    }

    /** D-013：复合查询低库存 SKU（避免 Agent 对每个 SKU 重复 query_inventory） */
    private ToolDefinition lowStockSkusTool() {
        return new ToolDefinition(
                "get_low_stock_skus",
                "列出当前库存低于安全库存的 SKU 清单（含仓库、在库/可用量、安全库存、缺货量）。用于补货决策：一次调用拿到所有需要补货的商品，比逐个 query_inventory 更高效。",
                List.of(
                        new ToolDefinition.ParamDef("warehouseCode", "仓库编码，可选；不传则查全部仓库", "string")
                ),
                List.of());
    }

    /** STEP-19：报表自然语言生成（复用服务端统计聚合） */
    private ToolDefinition biReportTool() {
        return new ToolDefinition(
                "generate_bi_report",
                "生成一份结构化的库存运营分析报告（BI 大屏数据汇总）：含总览 KPI、各仓库库存、滞销 TOP、动销率、低库存预警 TOP，以及补货/滞销建议清单。用户问'给我一份库存报告/分析一下仓库运营情况/有哪些要处理的'时优先调用，返回结构化数据供你转述成中文报告。",
                List.of(),
                List.of());
    }

    /** STEP-19：销量预测（基于出库流水时序） */
    private ToolDefinition forecastSalesTool() {
        return new ToolDefinition(
                "forecast_sales",
                "基于最近 N 天的出库流水（inventory_log 的 OUT）按 SKU 做轻量销量预测：返回每个有出库商品的历史日均出库、未来 7 天预测出库量、以及趋势（up 上升/down 下降/flat 持平）。用户问'哪些商品好卖/未来一周要备多少货/销量预测'时调用。",
                List.of(
                        new ToolDefinition.ParamDef("days", "历史统计窗口天数，默认30，可选", "integer"),
                        new ToolDefinition.ParamDef("topN", "返回销量最高的前 N 个商品，默认10，可选", "integer")
                ),
                List.of());
    }

    /** STEP-19：RAG 客服知识检索（商品/订单） */
    private ToolDefinition searchKnowledgeTool() {
        return new ToolDefinition(
                "search_knowledge",
                "按关键词检索本租户的商品（名称/SKU）与订单（买家/单号/地址/备注），返回命中的商品与订单列表，作为回答的知识依据。用户问某个具体商品或某个买家/订单时调用，先检索再基于检索结果回答，不要凭空编造。",
                List.of(
                        new ToolDefinition.ParamDef("keyword", "检索关键词，如商品名、SKU、买家姓名、订单号", "string")
                ),
                List.of("keyword"));
    }
}