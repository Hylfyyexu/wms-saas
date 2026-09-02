package com.wms.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 拣货单明细实体，对应 picking_item 表
 *
 * <p>一条拣货明细对应：拣货单 + 关联订单 + 商品 + 库位 + 应拣/已拣数量。
 * <b>order_id 关联订单（D-010 方案A：拣货单与订单 1:1）。</b>
 */
@Data
@TableName("picking_item")
public class PickingItem {

    /** 雪花 ID，自动填充 */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 租户 ID —— 拦截器自动设置/过滤 */
    private Long tenantId;

    /** 拣货单 ID，逻辑外键 -> picking.id */
    private Long pickingId;

    /** 关联订单 ID（D-010方案A: 一一对应） */
    private Long orderId;

    /** 商品 ID */
    private Long goodsId;

    /** 拣货库位 ID */
    private Long locationId;

    /** 应拣数量 */
    private Integer quantity;

    /** 已拣数量 */
    private Integer pickedQty;

    @TableLogic
    private Integer isDeleted;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;
}
