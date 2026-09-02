package com.wms.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 仓库实体，对应 warehouse 表
 *
 * <p>这是 STEP-04 的第一张业务表，走多租户隔离（不在白名单）。
 * 关键点：
 * <ul>
 *   <li><b>tenant_id</b>：业务表必须带。由 TenantLineInnerInterceptor 自动拼条件，
 *       不需要手动写 where tenant_id。</li>
 *   <li><b>warehouse_code 租户内唯一</b>：唯一索引 (tenant_id, warehouse_code)，
 *       不同租户可以用相同编码，同租户内不能重复。</li>
 *   <li>@TableLogic 逻辑删除：删除转 UPDATE is_deleted=1，保留数据可追溯。</li>
 * </ul>
 */
@Data
@TableName("warehouse")
public class Warehouse {

    /** 雪花 ID，自动填充 */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 租户 ID —— 由拦截器自动设置/过滤，业务代码不手动赋值 */
    private Long tenantId;

    /** 仓库编码，租户内唯一 */
    private String warehouseCode;

    /** 仓库名称 */
    private String name;

    /** 类型: 1中心仓 2前置仓 */
    private Integer type;

    /** 仓库地址 */
    private String address;

    /** 状态: 1启用 0停用 */
    private Integer status;

    @TableLogic
    private Integer isDeleted;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;
}
