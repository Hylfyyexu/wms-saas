package com.wms.common;

import lombok.Data;

import java.io.Serializable;

/**
 * 统一返回体
 *
 * <p>所有接口都返回这个结构，前端 Axios 响应拦截器据此统一处理。
 * 设计要点：
 * <ol>
 *   <li><b>为什么 code 用 200 表示成功</b>：HTTP 状态码只有 10 多个，表达不了业务语义。
 *       我们自定义 code，200=成功，400/401/403/500 等与 HTTP 对齐，前端好理解。</li>
 *   <li><b>为什么用泛型 &lt;T&gt;</b>：data 字段可能是对象、列表、分页，泛型让调用处
 *       拿到强类型，不用手写强转。</li>
 * </ol>
 *
 * @param <T> 数据类型
 */
@Data
public class Result<T> implements Serializable {

    /** 业务状态码，200 成功 */
    private Integer code;
    /** 提示信息 */
    private String message;
    /** 数据载荷 */
    private T data;

    public Result() {
    }

    public Result(Integer code, String message, T data) {
        this.code = code;
        this.message = message;
        this.data = data;
    }

    // ===== 静态工厂方法（推荐用这些，避免手写 new）=====

    public static <T> Result<T> success() {
        return new Result<>(200, "success", null);
    }

    public static <T> Result<T> success(T data) {
        return new Result<>(200, "success", data);
    }

    public static <T> Result<T> success(String message, T data) {
        return new Result<>(200, message, data);
    }

    public static <T> Result<T> error(Integer code, String message) {
        return new Result<>(code, message, null);
    }

    public static <T> Result<T> error(String message) {
        return new Result<>(500, message, null);
    }

    /**
     * 分页返回体。分页数据用一个 PageResult 包装，
     * 这样前端统一取 data.records 和 data.total。
     */
    public static <T> Result<PageResult<T>> page(long total, java.util.List<T> records) {
        return Result.success(PageResult.of(total, records));
    }
}
