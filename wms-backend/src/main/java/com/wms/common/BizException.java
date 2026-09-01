package com.wms.common;

import lombok.Getter;

/**
 * 业务异常
 *
 * <p>用法：Service 层遇到可预期的业务错误（如"库存不足""租户已停用"）时，直接
 * {@code throw new BizException(500, "库存不足")}，由 GlobalExceptionHandler 统一捕获
 * 并转成标准 Result 返回，前端拿到友好的中文提示。
 *
 * <p><b>为什么需要它，而不是直接返回 null 或抛 RuntimeException？</b>
 * <ul>
 *   <li>抛异常比返回 null 更能保证"不会静默吞掉错误"——调用方忘了判 null 也不会出错。</li>
 *   <li>统一异常处理器把堆栈日志记下来，排查问题方便。</li>
 *   <li>事务回滚依赖异常：@Transactional 方法内抛异常会自动回滚，返回 null 不会。</li>
 * </ul>
 */
@Getter
public class BizException extends RuntimeException {

    /** 业务状态码，默认 500 */
    private final Integer code;

    public BizException(String message) {
        super(message);
        this.code = 500;
    }

    public BizException(Integer code, String message) {
        super(message);
        this.code = code;
    }
}
