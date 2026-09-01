package com.wms.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 库存流水实体，对应 inventory_log 表
 *
 * <p>库存主档只存当前量，<b>所有变动必须在这里留痕</b>，用于对账、追溯、Agent 分析。
 * 关键点：
 * <ul>
 *   <li>change_type：IN入库 / OUT出库 / ADJUST盘点调整 / FREEZE冻结 / UNFREEZE解冻。</li>
 *   <li>change_qty：正数增加、负数减少（OUT 为负数）。</li>
 *   <li>before_qty / after_qty：变动前后的 quantity，用于对账和 Agent 滞销分析（D-014）。</li>
 *   <li>ref_no：关联业务单号（入库单/出库单/盘点单号），按单号追溯流水。</li>
 * </ul>
 */
@Data
@TableName("inventory_log")
public class InventoryLog {

    /** 雪花 ID */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 租户 ID */
    private Long tenantId;

    /** 仓库 ID */
    private Long warehouseId;

    /** 库位 ID */
    private Long locationId;

    /** 商品 ID */
    private Long goodsId;

    /** 变动类型: IN/OUT/ADJUST/FREEZE/UNFREEZE */
    private String changeType;

    /** 变动数量（正数增/负数减） */
    private Integer changeQty;

    /** 变动前在库数量 */
    private Integer beforeQty;

    /** 变动后在库数量 */
    private Integer afterQty;

    /** 关联业务单号 */
    private String refNo;

    /** 操作人 ID */
    private Long operatorId;

    /** 备注 */
    private String remark;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;
}
