package com.wms.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 入库单主表实体，对应 stock_in 表
 *
 * <p><b>状态机（F11，本 STEP 核心）：</b>
 * <pre>
 *   草稿(0) --提交--> 待审核(1) --审核通过--> 已审核(2) --执行入库--> 已完成(3)
 *                          |--驳回--> 草稿(0)
 * </pre>
 *
 * <p>关键点：
 * <ul>
 *   <li><b>status 用 TINYINT 存枚举序号</b>，配合 StockInStatus 枚举做显式状态校验，
 *       防止非法跳转（比如草稿直接"执行入库"）。这是面试亮点「状态机驱动的单据流程」。</li>
 *   <li>source（来源）取值见 D-011：PURCHASE采购 / RETURN退货 / TRANSFER调拨 / OTHER其他。</li>
 *   <li>in_no（入库单号）用 BizNoGenerator 生成，格式 IN + yyyyMMdd + 4位序号，唯一索引 uk_in_no。</li>
 *   <li>operator_id 创建人、auditor_id 审核人、audit_time 审核时间，审核通过时写入。</li>
 * </ul>
 */
@Data
@TableName("stock_in")
public class StockIn {

    /** 雪花 ID，自动填充 */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 租户 ID —— 拦截器自动设置/过滤 */
    private Long tenantId;

    /** 入库单号: IN + yyyyMMdd + 4位序号，唯一 */
    private String inNo;

    /** 入库仓库 ID（逻辑外键 -> warehouse.id） */
    private Long warehouseId;

    /** 来源: PURCHASE采购 / RETURN退货 / TRANSFER调拨 / OTHER其他（D-011） */
    private String source;

    /** 状态: 0草稿 1待审核 2已审核 3已完成 4已驳回（见 StockInStatus 枚举） */
    private Integer status;

    /** 创建人 ID */
    private Long operatorId;

    /** 审核人 ID */
    private Long auditorId;

    /** 审核时间 */
    private LocalDateTime auditTime;

    /** 备注。source=OTHER 时必填 */
    private String remark;

    @TableLogic
    private Integer isDeleted;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;
}
