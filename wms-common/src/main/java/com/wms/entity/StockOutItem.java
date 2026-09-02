package com.wms.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 出库单明细实体，对应 stock_out_item 表
 *
 * <p>与入库单明细结构一致（stock_out_id + goods_id + quantity）。
 * <b>一期无 location_id</b>——出库时由 StockOutService 解析该仓库下
 * "该商品有可用库存的库位"作为扣减目标，传给 InventoryService.deduct()。
 */
@Data
@TableName("stock_out_item")
public class StockOutItem {

    /** 雪花 ID，自动填充 */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 租户 ID —— 拦截器自动设置/过滤 */
    private Long tenantId;

    /** 出库单 ID，逻辑外键 -> stock_out.id */
    private Long stockOutId;

    /** 商品 ID（SKU） */
    private Long goodsId;

    /** 出库数量 */
    private Integer quantity;

    /** 备注 */
    private String remark;

    @TableLogic
    private Integer isDeleted;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;
}
