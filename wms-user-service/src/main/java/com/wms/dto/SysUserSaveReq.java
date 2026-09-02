package com.wms.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * 账号保存请求（F4 账号管理）
 *
 * <p>新增 / 编辑共用。安全设计（防越权）：
 * <ul>
 *   <li>username / roleId / tenantId 均<b>不由前端指定</b>——后端按当前登录者角色与租户域
 *       自动推断（创建操作员时自动带当前租户 tenant_id，见 D-004）。</li>
 *   <li>{@code password} 仅新增时使用；编辑传入会被忽略，改密走专门的
 *       {@code PUT /api/sys-user/{id}/password} 接口。</li>
 * </ul>
 */
@Data
public class SysUserSaveReq {

    /** 新增为空，编辑必填 */
    private Long id;

    /** 登录用户名，全局唯一（uk_username） */
    @NotBlank(message = "用户名不能为空")
    private String username;

    /** 昵称/真实姓名 */
    private String nickname;

    /** 初始密码（仅新增时必填，编辑时忽略——校验放在 Service.create 里，避免编辑被误拦） */
    private String password;

    /** 状态：1启用 0停用（仅编辑时允许变更） */
    private Integer status;
}
