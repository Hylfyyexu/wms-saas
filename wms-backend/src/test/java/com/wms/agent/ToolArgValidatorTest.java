package com.wms.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Function Calling 参数校验器测试（W1）
 *
 * <p>这些用例锁定的都是**真实会造成数据事故的非法输入**：
 * 负数量出库、超大数量、编造枚举值、缺必填、明细元素非法等。
 * 校验器是「模型不可信」这一前提下最后一道代码防线，必须有用例覆盖。
 */
class ToolArgValidatorTest {

    private final ObjectMapper om = new ObjectMapper();
    private ToolArgValidator validator;

    /** 与 ToolRegistry 中 create_stock_out 的参数结构保持一致 */
    private ToolDefinition writeTool() {
        ToolDefinition.ParamDef warehouse = new ToolDefinition.ParamDef(
                "warehouseCode", "出库仓库编码", "string");

        ToolDefinition.ParamDef sku = new ToolDefinition.ParamDef("skuCode", "SKU编码", "string");
        sku.setMinLength(1);
        sku.setMaxLength(64);

        ToolDefinition.ParamDef qty = new ToolDefinition.ParamDef(
                "quantity", "数量", "integer");
        qty.setMinimum(1d);
        qty.setMaximum(10000d);

        Map<String, ToolDefinition.ParamDef> itemProps = new LinkedHashMap<>();
        itemProps.put("skuCode", sku);
        itemProps.put("quantity", qty);

        ToolDefinition.ParamDef items = new ToolDefinition.ParamDef("items", "明细", "array");
        items.setItemType("object");
        items.setItemProps(itemProps);
        items.setItemRequired(List.of("skuCode", "quantity"));

        ToolDefinition.ParamDef type = new ToolDefinition.ParamDef("type", "出库类型", "string");
        type.setEnumValues(List.of("SALES", "PICK", "DAMAGE", "TRANSFER"));

        ToolDefinition def = new ToolDefinition(
                "create_stock_out", "创建出库单",
                List.of(warehouse, type, items),
                List.of("warehouseCode", "items"));
        def.setWriteOperation(true);
        return def;
    }

    private JsonNode json(String s) {
        try {
            return om.readTree(s);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private ToolArgValidator.Result validate(String argsJson) {
        return validator.validate(writeTool(), json(argsJson));
    }

    @BeforeEach
    void setUp() {
        validator = new ToolArgValidator();
    }

    // ==================== 合法输入 ====================

    @Test
    @DisplayName("合法参数通过校验")
    void validArgsPass() {
        var r = validate("""
                {"warehouseCode":"WH001","type":"SALES",
                 "items":[{"skuCode":"SKU001","quantity":20}]}
                """);
        assertTrue(r.valid(), "应通过，实际错误：" + r.message());
        assertTrue(r.errors().isEmpty());
    }

    @Test
    @DisplayName("多明细、边界数量（1 与 10000）都合法")
    void boundaryQuantitiesPass() {
        assertTrue(validate("""
                {"warehouseCode":"WH001","items":[{"skuCode":"A","quantity":1}]}
                """).valid());

        assertTrue(validate("""
                {"warehouseCode":"WH001","items":[{"skuCode":"A","quantity":10000}]}
                """).valid());

        assertTrue(validate("""
                {"warehouseCode":"WH001","items":[
                   {"skuCode":"A","quantity":1},{"skuCode":"B","quantity":10000}]}
                """).valid());
    }

    // ==================== ★ 核心：数量约束 ====================

    @Test
    @DisplayName("★ 负数量必须被拒绝（负数量出库等于凭空加库存）")
    void negativeQuantityRejected() {
        var r = validate("""
                {"warehouseCode":"WH001","items":[{"skuCode":"SKU001","quantity":-5}]}
                """);
        assertFalse(r.valid(), "负数量必须拦截");
        assertTrue(r.message().contains("quantity"), "错误信息应指向 quantity：" + r.message());
        assertTrue(r.message().contains("≥ 1"), "错误信息应说明下界：" + r.message());
    }

    @Test
    @DisplayName("★ 数量为 0 必须被拒绝")
    void zeroQuantityRejected() {
        var r = validate("""
                {"warehouseCode":"WH001","items":[{"skuCode":"SKU001","quantity":0}]}
                """);
        assertFalse(r.valid(), "0 必须拦截");
    }

    @Test
    @DisplayName("★ 超大数量必须被拒绝（幻觉/提示词注入）")
    void hugeQuantityRejected() {
        var r = validate("""
                {"warehouseCode":"WH001","items":[{"skuCode":"SKU001","quantity":999999999}]}
                """);
        assertFalse(r.valid(), "超大数量必须拦截");
        assertTrue(r.message().contains("≤ 10000"), "应说明上界：" + r.message());
    }

    @Test
    @DisplayName("小数数量必须被拒绝（库存是整数）")
    void decimalQuantityRejected() {
        var r = validate("""
                {"warehouseCode":"WH001","items":[{"skuCode":"SKU001","quantity":1.5}]}
                """);
        assertFalse(r.valid(), "小数必须拦截");
    }

    // ==================== 枚举约束 ====================

    @Test
    @DisplayName("编造的枚举值必须被拒绝（模型可能自创删除类语义）")
    void invalidEnumRejected() {
        var r = validate("""
                {"warehouseCode":"WH001","type":"DELETE_ALL",
                 "items":[{"skuCode":"SKU001","quantity":1}]}
                """);
        assertFalse(r.valid(), "非法枚举必须拦截");
        assertTrue(r.message().contains("DELETE_ALL"), "应回显非法值便于模型纠正：" + r.message());
        assertTrue(r.message().contains("SALES"), "应给出可选值：" + r.message());
    }

    // ==================== 必填与结构 ====================

    @Test
    @DisplayName("缺必填字段被拒绝")
    void missingRequiredRejected() {
        var r = validate("""
                {"type":"SALES","items":[{"skuCode":"SKU001","quantity":1}]}
                """);
        assertFalse(r.valid());
        assertTrue(r.message().contains("warehouseCode"), "应指出缺哪个字段：" + r.message());
    }

    @Test
    @DisplayName("明细数组为空被拒绝")
    void emptyItemsRejected() {
        var r = validate("""
                {"warehouseCode":"WH001","items":[]}
                """);
        assertFalse(r.valid());
        assertTrue(r.message().contains("items"), r.message());
    }

    @Test
    @DisplayName("明细元素缺 skuCode 或 quantity 被拒绝，且错误信息带下标")
    void itemMissingFieldRejected() {
        var r = validate("""
                {"warehouseCode":"WH001","items":[{"skuCode":"SKU001","quantity":5},{"quantity":3}]}
                """);
        assertFalse(r.valid());
        assertTrue(r.message().contains("items[1]"), "应定位到具体元素：" + r.message());
    }

    @Test
    @DisplayName("items 传成对象（不是数组）被拒绝")
    void itemsWrongTypeRejected() {
        var r = validate("""
                {"warehouseCode":"WH001","items":{"skuCode":"A","quantity":1}}
                """);
        assertFalse(r.valid());
        assertTrue(r.message().contains("必须是数组"), r.message());
    }

    @Test
    @DisplayName("arguments 不是 JSON 对象被拒绝")
    void nonObjectArgsRejected() {
        assertFalse(validator.validate(writeTool(), json("[]")).valid());
        assertFalse(validator.validate(writeTool(), json("\"abc\"")).valid());
    }

    // ==================== 容错：模型把整数写成字符串 ====================

    @Test
    @DisplayName("整数写成字符串 \"20\" 应被容忍（模型常见行为）")
    void stringIntegerTolerated() {
        var r = validate("""
                {"warehouseCode":"WH001","items":[{"skuCode":"SKU001","quantity":"20"}]}
                """);
        assertTrue(r.valid(), "字符串数字应容忍，实际：" + r.message());
    }

    @Test
    @DisplayName("但字符串数字同样要受范围约束")
    void stringIntegerStillRangeChecked() {
        var r = validate("""
                {"warehouseCode":"WH001","items":[{"skuCode":"SKU001","quantity":"-3"}]}
                """);
        assertFalse(r.valid(), "字符串形式的负数量也要拦截");
    }

    // ==================== 读工具（无约束参数）====================

    @Test
    @DisplayName("读工具的 days 参数受范围约束")
    void readToolRangeChecked() {
        ToolDefinition.ParamDef days = new ToolDefinition.ParamDef("days", "天数", "integer");
        days.setMinimum(1d);
        days.setMaximum(365d);
        ToolDefinition def = new ToolDefinition("query_inventory_log", "查流水",
                List.of(days), List.of());

        assertTrue(validator.validate(def, json("{\"days\":30}")).valid());
        assertFalse(validator.validate(def, json("{\"days\":999}")).valid(),
                "超范围天数应拦截");
        assertFalse(validator.validate(def, json("{\"days\":-1}")).valid());
    }

    @Test
    @DisplayName("读工具的所有参数可选，空对象应通过")
    void readToolAllOptionalPasses() {
        ToolDefinition.ParamDef days = new ToolDefinition.ParamDef("days", "天数", "integer");
        ToolDefinition def = new ToolDefinition("query_inventory_log", "查流水",
                List.of(days), List.of());
        assertTrue(validator.validate(def, json("{}")).valid());
    }

    // ==================== 错误信息质量（影响模型能否自我纠正）====================

    @Test
    @DisplayName("★ 错误信息必须带字段路径与当前值，否则模型会反复重试同样的错误参数")
    void errorMessageIsActionable() {
        var r = validate("""
                {"warehouseCode":"WH001","items":[{"skuCode":"SKU001","quantity":-5}]}
                """);
        String msg = r.message();
        assertTrue(msg.contains("items[0].quantity"), "应带完整字段路径：" + msg);
        assertTrue(msg.contains("-5"), "应带当前值：" + msg);
    }

    @Test
    @DisplayName("多个错误应一次性全部返回，而不是只报第一个")
    void multipleErrorsReportedTogether() {
        var r = validate("""
                {"items":[{"skuCode":"SKU001","quantity":-5}]}
                """);
        assertFalse(r.valid());
        assertTrue(r.errors().size() >= 2,
                "应同时报出缺 warehouseCode 与数量非法，实际：" + r.message());
    }
}
