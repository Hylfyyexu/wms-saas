package com.wms.agent;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 工具定义（全局开发文档 §7.2）
 *
 * <p>描述一个 Agent 可调用工具的「名字 + 说明 + 参数 JSON Schema」，按 DeepSeek Function-Call
 * 规范输出，最终注入到大模型请求的 {@code tools} 数组里，让模型知道"有哪些工具可用、怎么传参"。
 *
 * <p><b>序列化格式（发送给大模型）：</b>
 * <pre>
 * {
 *   "type": "function",
 *   "function": {
 *     "name": "query_inventory",
 *     "description": "查询某个仓库下某个商品的当前库存",
 *     "parameters": {
 *       "type": "object",
 *       "properties": {
 *         "warehouseCode": {"type":"string","description":"仓库编码"},
 *         "skuCode":       {"type":"string","description":"商品SKU编码"}
 *       },
 *       "required": ["warehouseCode","skuCode"]
 *     }
 *   }
 * }
 * </pre>
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ToolDefinition {

    /** 工具名，唯一标识，模型用它来发起调用 */
    private String name;

    /** 工具说明，模型据此判断"什么场景该用我" */
    private String description;

    /** 参数定义列表（name → 描述 + 类型） */
    private List<ParamDef> params;

    /** 必填参数名 */
    private List<String> required;

    /**
     * 参数定义：名称 + 描述 + 类型。
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ParamDef {
        private String name;
        private String description;
        /** 默认 string；可为 integer/number/boolean */
        private String type = "string";
    }

    /**
     * 转成 DeepSeek Function-Call 规范的 tools 数组元素。
     */
    public Map<String, Object> toSchema() {
        Map<String, Object> function = new LinkedHashMap<>();
        function.put("name", name);
        function.put("description", description);

        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("type", "object");
        Map<String, Object> properties = new LinkedHashMap<>();
        for (ParamDef p : params) {
            Map<String, Object> prop = new LinkedHashMap<>();
            prop.put("type", p.getType());
            prop.put("description", p.getDescription());
            properties.put(p.getName(), prop);
        }
        parameters.put("properties", properties);
        parameters.put("required", required);
        function.put("parameters", parameters);

        Map<String, Object> tool = new LinkedHashMap<>();
        tool.put("type", "function");
        tool.put("function", function);
        return tool;
    }
}