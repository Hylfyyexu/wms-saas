package com.wms.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 电商订单明细实体，对应 wms_order_item 表
 */
@Data
@TableName("wms_order_item")
public class WmsOrderItem {

    /** 雪花 ID，自动填充 */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 租户 ID —— 拦截器自动设置/过滤 */
    private Long tenantId;

    /** 订单 ID，逻辑外键 -> wms_order.id */
    private Long orderId;

    /** 商品 ID（SKU） */
    private Long goodsId;

    /** 购买数量 */
    private Integer quantity;

    @TableLogic
    private Integer isDeleted;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;
}
