package com.wms.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 启停用请求体：{@code { "status": 0 }} —— 平台启停租户 / 租户管理员启停账号共用。
 * 放在 body 而不是 query string，是为了配合前端统一的 put(url, data) 封装。
 */
@Data
public class StatusReq {

    /** 1=启用 0=停用 */
    @NotNull(message = "状态值不能为空")
    private Integer status;
}
