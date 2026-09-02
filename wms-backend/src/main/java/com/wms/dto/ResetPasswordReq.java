package com.wms.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 重置密码请求（F4：重置本租户操作员密码）
 */
@Data
public class ResetPasswordReq {

    /** 新密码 */
    @NotBlank(message = "新密码不能为空")
    @Size(min = 6, max = 32, message = "密码长度须在 6~32 位之间")
    private String newPassword;
}
