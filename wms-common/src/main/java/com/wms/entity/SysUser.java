package com.wms.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 用户实体，对应 sys_user 表
 *
 * <p>注意点：
 * <ul>
 *   <li>@TableLogic —— 逻辑删除字段，Mybatis-Plus 会自动把"删除"转成 UPDATE is_deleted=1，
 *       查的时候自动加 WHERE is_deleted=0。</li>
 *   <li>@JsonIgnore password —— 序列化时永远不返回密码给前端，防止泄露。</li>
 *   <li>tenant_id 平台管理员为 null（D-004）。</li>
 * </ul>
 */
@Data
@TableName("sys_user")
public class SysUser {

    /** 雪花 ID，自动填充 */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    private String username;

    /** 加密后的密码，绝不出现在 JSON 里 */
    @JsonIgnore
    private String password;

    private String nickname;

    private Long roleId;

    /** 平台管理员为 null */
    private Long tenantId;

    private Integer status;

    @TableLogic
    private Integer isDeleted;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;
}
