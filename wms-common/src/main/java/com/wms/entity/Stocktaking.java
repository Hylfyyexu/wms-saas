package com.wms.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 盘点单主表实体，对应 stocktaking 表
 *
 * <p><b>盘点流程（F13）：</b>
 * <pre>
 *   草稿(0) --发起盘点--> 盘点中(1) --录入实盘完成--> 待确认(2) --确认--> 已完成(3)
 * </pre>
 *
 * <p><b>设计要点：</b>
 * <ul>
 *   <li><b>发起盘点</b>：扫描该仓库下所有有库存的 (库位,SKU)，生成明细并锁定 book_qty（账面数）。</li>
 *   <li><b>录入实盘</b>：对每条明细设 real_qty，系统算 diff = real - book。</li>
 *   <li><b>确认盘点</b>：调 InventoryService.adjust 按实盘修正库存 + 写 ADJUST 差异流水。</li>
 *   <li>take_no 单号：TK + yyyyMMdd + 4位序号。</li>
 * </ul>
 */
@Data
@TableName("stocktaking")
public class Stocktaking {

    /** 雪花 ID，自动填充 */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 租户 ID —— 拦截器自动设置/过滤 */
    private Long tenantId;

    /** 盘点单号: TK + yyyyMMdd + 4位序号 */
    private String takeNo;

    /** 盘点仓库 ID */
    private Long warehouseId;

    /** 状态: 0草稿 1盘点中 2待确认 3已完成 */
    private Integer status;

    /** 发起人 ID */
    private Long operatorId;

    /** 确认时间 */
    private LocalDateTime confirmTime;

    /** 备注 */
    private String remark;

    @TableLogic
    private Integer isDeleted;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;
}
