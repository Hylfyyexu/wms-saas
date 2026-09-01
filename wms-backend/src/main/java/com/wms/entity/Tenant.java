package com.wms.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 租户实体，对应 tenant 表（平台级，无租户概念）
 */
@Data
@TableName("tenant")
public class Tenant {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    private String tenantName;

    private String contact;

    private String phone;

    /** 套餐 ID，逻辑外键 -> tenant_package.id */
    private Long packageId;

    /** 到期时间，定时任务扫描（D-005） */
    private LocalDateTime expireTime;

    private Integer status;

    @TableLogic
    private Integer isDeleted;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;
}
