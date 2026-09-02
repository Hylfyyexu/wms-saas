package com.wms.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 租户保存请求（F1 租户管理）
 *
 * <p>新增 / 编辑共用：
 * <ul>
 *   <li>新增时 {@code id} 为空；编辑时必填（Controller/Service 校验）。</li>
 *   <li>{@code adminUsername/adminPassword} 仅<b>新增</b>时生效——创建租户的同时，
 *       在同一事务里创建该租户的初始「租户管理员」账号（否则租户无人能登录）。
 *       编辑时传了也会被忽略（防止覆盖已有管理员）。</li>
 *   <li>{@code expireTime} 套餐到期时间，D-005 定时任务按它自动停用租户。</li>
 * </ul>
 */
@Data
public class TenantSaveReq {

    /** 新增为空，编辑必填 */
    private Long id;

    /** 租户名称（唯一 uk_tenant_name） */
    @NotBlank(message = "租户名称不能为空")
    private String tenantName;

    private String contact;

    private String phone;

    /** 套餐 ID（逻辑外键 tenant_package.id），新增时必填 */
    @NotNull(message = "请选择套餐")
    private Long packageId;

    /** 到期时间；为空时新增默认当前时间 + 1 年 */
    private LocalDateTime expireTime;

    /** 初始管理员用户名（仅新增） */
    private String adminUsername;

    /** 初始管理员密码（仅新增） */
    private String adminPassword;
}
