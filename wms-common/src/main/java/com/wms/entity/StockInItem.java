package com.wms.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 入库单明细实体，对应 stock_in_item 表
 *
 * <p><b>设计说明：</b>
 * <ul>
 *   <li>一个入库单（stock_in）对应多条明细（stock_in_item），即"单头 + 行"结构（主从表）。</li>
 *   <li>stock_in_id 是逻辑外键指向 stock_in.id，通过它把明细挂到主单下。</li>
 *   <li><b>一期没有 location_id（库位）字段</b>——入库默认进"收货区库位"（type=1），
 *       执行入库时由 StockInService 解析该仓库的收货区库位传给 InventoryService.add()。
 *       如需库位级入库，二期再给明细表加 location_id。</li>
 *   <li>quantity 必须大于 0，由入参 DTO 校验。</li>
 * </ul>
 */
@Data
@TableName("stock_in_item")
public class StockInItem {

    /** 雪花 ID，自动填充 */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 租户 ID —— 拦截器自动设置/过滤 */
    private Long tenantId;

    /** 入库单 ID，逻辑外键 -> stock_in.id */
    private Long stockInId;

    /** 商品 ID（SKU） */
    private Long goodsId;

    /** 入库数量 */
    private Integer quantity;

    /** 备注 */
    private String remark;

    @TableLogic
    private Integer isDeleted;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;
}
