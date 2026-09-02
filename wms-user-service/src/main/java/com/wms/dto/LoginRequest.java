package com.wms.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * 登录请求 DTO
 *
 * <p>@NotBlank 依赖 spring-boot-starter-validation。
 * 参数为空时，GlobalExceptionHandler 会捕获 MethodArgumentNotValidException，
 * 返回 400 + 字段错误信息。
 */
@Data
public class LoginRequest {

    @NotBlank(message = "用户名不能为空")
    private String username;

    @NotBlank(message = "密码不能为空")
    private String password;
}
