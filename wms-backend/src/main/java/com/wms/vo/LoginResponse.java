package com.wms.vo;

import lombok.Data;

/**
 * 登录响应 VO
 *
 * <p>登录成功后返回：Token + 用户基本信息 + 角色编码。
 * 前端存下 token，后续请求带 Authorization: Bearer xxx。
 * roleCode 用于前端控制菜单显示（平台管理员看租户管理，租户看业务菜单）。
 */
@Data
public class LoginResponse {

    private String token;
    private Long userId;
    private String username;
    private String nickname;
    private Long tenantId;
    private Long roleId;
    /** 角色编码: PLATFORM / TENANT_ADMIN / OPERATOR */
    private String roleCode;
}
