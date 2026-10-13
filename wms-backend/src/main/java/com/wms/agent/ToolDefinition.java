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
 * <p>描述一个 Agent 可调用工具的「名字 + 说明 + 参数 JSON Schema + 读写属性」，
 * 按 DeepSeek Function-Call 规范输出，注入到大模型请求的 {@code tools} 数组，
 * 让模型知道"有哪些工具可用、怎么传参"。
 *
 * <p><b>为什么 schema 里要带 minimum / maximum / enum 这些约束？</b><br>
 * 约束写进 schema 有两个作用：① 模型看到约束后更少生成非法值（事前预防）；
 * ② 服务端用同一份定义做校验（事后拦截）。两者共用一份 schema，
 * 不会出现"发给模型说可以、服务端校验说不行"的不一致。
 *
 * @see ToolArgValidator 使用同一份约束做服务端校验
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ToolDefinition {

    /** 工具名，唯一标识，模型用它来发起调用 */
    private String name;

    /** 工具说明，模型据此判断"什么场景该用我" */
    private String description;

    /** 参数定义列表 */
    private List<ParamDef> params;

    /** 必填参数名 */
    private List<String> required;

    /**
     * 是否为写操作。
     *
     * <p>写操作（创建出入库单等）**不直接执行**，而是返回操作预览 + 一次性令牌，
     * 由用户在前端确认后才真正落库 —— 防止模型幻觉或提示词注入导致误写数据。
     */
    private boolean writeOperation;

    /** 兼容既有调用：默认按读操作处理（读工具直接执行） */
    public ToolDefinition(String name, String description, List<ParamDef> params, List<String> required) {
        this(name, description, params, required, false);
    }

    /**
     * 参数定义：名称 + 描述 + 类型 + 校验约束。
     *
     * <p>标量参数用 minimum/maximum/minLength/maxLength/enumValues；
     * 数组参数用 {@link #itemProps} 描述元素结构（元素为对象时）。
     */
    @Data
    @NoArgsConstructor
    public static class ParamDef {

        private String name;
        private String description;
        /** string / integer / number / boolean / array */
        private String type = "string";

        /** 数值下界（integer/number 生效） */
        private Double minimum;
        /** 数值上界（integer/number 生效） */
        private Double maximum;
        /** 字符串最小长度 */
        private Integer minLength;
        /** 字符串最大长度 */
        private Integer maxLength;
        /** 枚举可选值（string 生效） */
        private List<String> enumValues;

        // ---------- type=array 时描述元素结构 ----------
        /** 数组元素类型（通常为 object） */
        private String itemType;
        /** 元素对象的字段：字段名 → 字段约束（ParamDef） */
        private Map<String, ParamDef> itemProps;
        /** 元素对象内的必填字段 */
        private List<String> itemRequired;

        public ParamDef(String name, String description, String type) {
            this.name = name;
            this.description = description;
            this.type = type;
        }

        public ParamDef(String name, String description, String type, Double minimum, Double maximum) {
            this(name, description, type);
            this.minimum = minimum;
            this.maximum = maximum;
        }

        /** 生成发给模型的 properties 片段 */
        Map<String, Object> toPropertySchema() {
            Map<String, Object> prop = new LinkedHashMap<>();
            prop.put("type", type);
            prop.put("description", description);
            if (minimum != null) prop.put("minimum", minimum);
            if (maximum != null) prop.put("maximum", maximum);
            if (minLength != null) prop.put("minLength", minLength);
            if (maxLength != null) prop.put("maxLength", maxLength);
            if (enumValues != null && !enumValues.isEmpty()) prop.put("enum", enumValues);
            if ("array".equals(type)) {
                prop.put("items", itemSchema());
            }
            return prop;
        }

        /** 数组元素 schema；未声明 itemProps 时退化为宽松的 object */
        private Map<String, Object> itemSchema() {
            Map<String, Object> item = new LinkedHashMap<>();
            String it = itemType == null ? (itemProps == null ? "object" : "object") : itemType;
            item.put("type", it);
            if (itemProps != null && !itemProps.isEmpty()) {
                Map<String, Object> subProps = new LinkedHashMap<>();
                for (Map.Entry<String, ParamDef> e : itemProps.entrySet()) {
                    subProps.put(e.getKey(), e.getValue().toPropertySchema());
                }
                item.put("properties", subProps);
            }
            if (itemRequired != null && !itemRequired.isEmpty()) {
                item.put("required", itemRequired);
            }
            return item;
        }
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
        for (ParamDef p : getParams()) {
            properties.put(p.getName(), p.toPropertySchema());
        }
        parameters.put("properties", properties);
        parameters.put("required", getRequired() == null ? List.of() : getRequired());
        function.put("parameters", parameters);

        Map<String, Object> tool = new LinkedHashMap<>();
        tool.put("type", "function");
        tool.put("function", function);
        return tool;
    }
}
