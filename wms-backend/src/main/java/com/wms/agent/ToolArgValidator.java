package com.wms.agent;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Function Calling 参数校验器（W1）
 *
 * <h3>要解决什么问题</h3>
 * 大模型返回的工具参数**不可信**，典型非法输入：
 * <ul>
 *   <li>数量为负或为 0（{@code "quantity": -5}）—— 负数量出库等于凭空加库存；</li>
 *   <li>数量大得离谱（{@code "quantity": 999999999}）—— 幻觉或提示词注入；</li>
 *   <li>编造不存在的枚举值（{@code "type": "DELETE_ALL"}）；</li>
 *   <li>缺必填字段、类型不对（把数字传成字符串、把对象传成数组）；</li>
 *   <li>明细数组元素缺字段、或元素内数量为负。</li>
 * </ul>
 * 这些参数一旦直接执行，就是真实的数据事故。本类在执行前拦截，
 * 并把**具体的错误原因**返回给模型让它自行纠正（见 {@link #validate} 的返回值）。
 *
 * <h3>为什么用同一份 ToolDefinition 校验</h3>
 * schema 既发给模型（事前约束）又用于本地校验（事后拦截），
 * 避免"发给模型的规则"和"服务端校验的规则"漂移。
 *
 * <h3>错误信息为什么要带字段路径和当前值</h3>
 * 校验失败后错误信息会回灌给模型让它重试。若只说"参数错误"，
 * 模型会反复用同一个错误参数重试；说清"quantity 必须 ≥ 1（当前 -5）"，
 * 模型才能改对。这是提示词工程里很实用的一条经验。
 */
@Slf4j
@Component
public class ToolArgValidator {

    /** 单次校验结果 */
    public record Result(boolean valid, List<String> errors) {

        public static Result ok() {
            return new Result(true, List.of());
        }

        public static Result fail(List<String> errors) {
            return new Result(false, errors);
        }

        /** 供回灌给模型的中文错误描述 */
        public String message() {
            return errors.isEmpty() ? "" : String.join("；", errors);
        }
    }

    /**
     * 按工具定义校验模型传来的参数。
     *
     * @param def  工具定义（含 schema 约束）
     * @param args 模型传来的参数（已解析为 JsonNode）
     * @return 校验结果；不通过时 errors 中包含可直接回灌给模型的中文说明
     */
    public Result validate(ToolDefinition def, JsonNode args) {
        List<String> errors = new ArrayList<>();

        if (args == null || !args.isObject()) {
            return Result.fail(List.of("arguments 必须是一个 JSON 对象"));
        }

        // 1. 未知字段：模型偶尔会自创字段名，静默忽略但记录（不报错，避免过度拦截）
        //    这里不加入 errors —— 多余字段不影响执行，报错反而干扰模型。

        // 2. 必填校验
        List<String> required = def.getRequired();
        if (required != null) {
            for (String r : required) {
                JsonNode v = args.get(r);
                if (v == null || v.isNull()) {
                    errors.add("缺少必填参数 " + r);
                } else if (v.isTextual() && v.asText().isBlank()) {
                    errors.add("参数 " + r + " 不能为空字符串");
                } else if (v.isArray() && v.isEmpty()) {
                    errors.add("参数 " + r + " 不能是空数组");
                }
            }
        }

        // 3. 逐字段校验（只校验 schema 中声明过的字段）
        for (ToolDefinition.ParamDef p : def.getParams()) {
            JsonNode v = args.get(p.getName());
            if (v == null || v.isNull()) {
                continue; // 可选参数缺失；必填缺失已在上面报过
            }
            validateParam(p, v, p.getName(), errors);
        }

        if (errors.isEmpty()) {
            return Result.ok();
        }
        log.warn("[tool-validate] 工具 {} 参数校验失败: {}", def.getName(), errors);
        return Result.fail(errors);
    }

    // ==================== 单字段校验 ====================

    private void validateParam(ToolDefinition.ParamDef p, JsonNode v, String path, List<String> errors) {
        switch (p.getType() == null ? "string" : p.getType()) {
            case "integer" -> validateInteger(p, v, path, errors);
            case "number" -> validateNumber(p, v, path, errors);
            case "boolean" -> {
                if (!v.isBoolean()) {
                    errors.add(path + " 必须是布尔值（true/false），当前为 " + brief(v));
                }
            }
            case "array" -> validateArray(p, v, path, errors);
            default -> validateString(p, v, path, errors);
        }
    }

    private void validateInteger(ToolDefinition.ParamDef p, JsonNode v, String path, List<String> errors) {
        if (!v.isNumber() && !v.isIntegralNumber()) {
            // 容忍模型把整数写成字符串（"20"），但仍要检查范围
            if (v.isTextual() && v.asText().matches("-?\\d+")) {
                checkRange(p, Long.parseLong(v.asText()), path, errors);
                return;
            }
            errors.add(path + " 必须是整数，当前为 " + brief(v));
            return;
        }
        if (!v.isIntegralNumber()) {
            errors.add(path + " 必须是整数（不能带小数），当前为 " + v.asText());
            return;
        }
        checkRange(p, v.asLong(), path, errors);
    }

    private void validateNumber(ToolDefinition.ParamDef p, JsonNode v, String path, List<String> errors) {
        if (!v.isNumber()) {
            errors.add(path + " 必须是数字，当前为 " + brief(v));
            return;
        }
        checkRange(p, v.asDouble(), path, errors);
    }

    private void checkRange(ToolDefinition.ParamDef p, double value, String path, List<String> errors) {
        if (p.getMinimum() != null && value < p.getMinimum()) {
            errors.add(path + " 必须 ≥ " + trim(p.getMinimum()) + "（当前 " + trim(value) + "）");
        }
        if (p.getMaximum() != null && value > p.getMaximum()) {
            errors.add(path + " 必须 ≤ " + trim(p.getMaximum()) + "（当前 " + trim(value) + "）");
        }
    }

    private void validateString(ToolDefinition.ParamDef p, JsonNode v, String path, List<String> errors) {
        if (!v.isTextual()) {
            errors.add(path + " 必须是字符串，当前为 " + brief(v));
            return;
        }
        String s = v.asText();
        if (p.getMinLength() != null && s.length() < p.getMinLength()) {
            errors.add(path + " 长度不能少于 " + p.getMinLength() + " 个字符");
        }
        if (p.getMaxLength() != null && s.length() > p.getMaxLength()) {
            errors.add(path + " 长度不能超过 " + p.getMaxLength() + " 个字符");
        }
        if (p.getEnumValues() != null && !p.getEnumValues().isEmpty() && !p.getEnumValues().contains(s)) {
            errors.add(path + " 只能是 " + String.join("/", p.getEnumValues()) + " 之一，当前为 \"" + s + "\"");
        }
    }

    private void validateArray(ToolDefinition.ParamDef p, JsonNode v, String path, List<String> errors) {
        if (!v.isArray()) {
            errors.add(path + " 必须是数组，当前为 " + brief(v));
            return;
        }
        if (v.isEmpty()) {
            errors.add(path + " 不能是空数组，至少需要一项");
            return;
        }
        Map<String, ToolDefinition.ParamDef> itemProps = p.getItemProps();
        List<String> itemRequired = p.getItemRequired();

        int idx = 0;
        for (JsonNode item : v) {
            String itemPath = path + "[" + idx + "]";
            if (!item.isObject()) {
                errors.add(itemPath + " 必须是对象，当前为 " + brief(item));
                idx++;
                continue;
            }
            // 元素必填
            if (itemRequired != null) {
                for (String r : itemRequired) {
                    JsonNode fv = item.get(r);
                    if (fv == null || fv.isNull() || (fv.isTextual() && fv.asText().isBlank())) {
                        errors.add(itemPath + " 缺少必填字段 " + r);
                    }
                }
            }
            // 元素字段约束（只校验 schema 声明过的）
            if (itemProps != null) {
                for (Map.Entry<String, ToolDefinition.ParamDef> e : itemProps.entrySet()) {
                    JsonNode fv = item.get(e.getKey());
                    if (fv == null || fv.isNull()) {
                        continue;
                    }
                    validateParam(e.getValue(), fv, itemPath + "." + e.getKey(), errors);
                }
            }
            // 明细条数上限，防止模型生成超大数组
            if (idx >= 100) {
                errors.add(path + " 明细条数不能超过 100 条");
                break;
            }
            idx++;
        }
    }

    // ==================== 工具方法 ====================

    /** 把节点压缩成简短描述，用于错误信息（避免把超长 JSON 回灌给模型） */
    private String brief(JsonNode v) {
        String s = v.toString();
        return s.length() <= 40 ? s : s.substring(0, 40) + "...";
    }

    /** 去掉 Double 的小数尾巴：20.0 → 20 */
    private String trim(double d) {
        return d == Math.floor(d) && !Double.isInfinite(d)
                ? String.valueOf((long) d)
                : String.valueOf(d);
    }
}
