package com.wms.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 库位实体，对应 location 表
 *
 * <p>库位挂在仓库下（warehouse_id 逻辑外键 -> warehouse.id），同一个仓库内编码唯一。
 * 注意点：
 * <ul>
 *   <li>warehouse_id 是逻辑外键，不建物理外键（互联网公司惯例，避免批量操作性能问题和分库分表阻碍）。</li>
 *   <li>新增库位时，Service 层要校验 warehouse_id 属于当前租户，防止把库位挂到别家仓库下。</li>
 *   <li>租户隔离靠拦截器自动处理 tenant_id。</li>
 * </ul>
 */
@Data
@TableName("location")
public class Location {

    /** 雪花 ID，自动填充 */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 租户 ID —— 拦截器自动设置/过滤 */
    private Long tenantId;

    /** 所属仓库 ID，逻辑外键 -> warehouse.id */
    private Long warehouseId;

    /** 库位编码，仓库内唯一 */
    private String locationCode;

    /** 类型: 1收货区 2存储区 3拣货区 4发货区 */
    private Integer type;

    /** 状态: 1启用 0停用 */
    private Integer status;

    /** 拣货坐标 X（栅格列），波次拣货路径规划用（二期 STEP-15） */
    private Integer coorX;

    /** 拣货坐标 Y（栅格行），波次拣货路径规划用（二期 STEP-15） */
    private Integer coorY;

    @TableLogic
    private Integer isDeleted;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;
}
