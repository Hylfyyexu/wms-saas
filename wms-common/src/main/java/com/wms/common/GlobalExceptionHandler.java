package com.wms.common;

import lombok.extern.slf4j.Slf4j;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 全局异常处理器
 *
 * <p>用 @RestControllerAdvice 拦截所有 Controller 抛出的异常，统一转成标准 Result。
 * 这样 Controller/Service 里就不用每个方法都 try-catch 了，代码干净。
 *
 * <p>处理优先级：@ExceptionHandler 会选最精确匹配的异常类型，所以：
 * <ul>
 *   <li>BizException → 返回它自带的 code + message</li>
 *   <li>参数校验异常 → 提取第一个字段错误信息，返回 400</li>
 *   <li>兜底 Exception → 记日志 + 返回 500，<b>不把堆栈泄露给前端</b>（安全）</li>
 * </ul>
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    /**
     * 业务异常。这是最常用的，Service 层抛的 BizException 都走这里。
     */
    @ExceptionHandler(BizException.class)
    public Result<Void> handleBiz(BizException e) {
        log.warn("业务异常: code={}, msg={}", e.getCode(), e.getMessage());
        return Result.error(e.getCode(), e.getMessage());
    }

    /**
     * @RequestBody 参数校验失败（@Valid + @NotNull 等注解）
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public Result<Void> handleValid(MethodArgumentNotValidException e) {
        FieldError fe = e.getBindingResult().getFieldError();
        String msg = fe == null ? "参数校验失败" : fe.getField() + ": " + fe.getDefaultMessage();
        log.warn("参数校验失败: {}", msg);
        return Result.error(400, msg);
    }

    /**
     * 表单绑定参数校验失败
     */
    @ExceptionHandler(BindException.class)
    public Result<Void> handleBind(BindException e) {
        FieldError fe = e.getBindingResult().getFieldError();
        String msg = fe == null ? "参数校验失败" : fe.getField() + ": " + fe.getDefaultMessage();
        log.warn("参数绑定失败: {}", msg);
        return Result.error(400, msg);
    }

    /**
     * 未知接口（路由不匹配、静态资源未找到）。Spring Boot 3.2+ 对无处理器的请求抛
     * NoResourceFoundException，本质是 404。归一到 body.code=404，避免被兜底处理器
     * 误判成 500 "系统繁忙"，让前端能正确区分「路径不存在」与「真实服务异常」。
     */
    @ExceptionHandler(NoResourceFoundException.class)
    public Result<Void> handleNoResource(NoResourceFoundException e) {
        log.warn("接口不存在: {}", e.getResourcePath());
        return Result.error(404, "接口不存在");
    }

    /**
     * 兜底异常。所有没被上面捕获的异常都到这里。
     * <b>关键：只记日志 + 返回模糊提示，绝不把 Exception 的堆栈 toString 返回给前端</b>，
     * 否则会暴露内部实现细节（表名、SQL、类名），这是安全底线。
     */
    @ExceptionHandler(Exception.class)
    public Result<Void> handleOther(Exception e) {
        log.error("系统异常", e);
        return Result.error(500, "系统繁忙，请稍后重试");
    }
}
