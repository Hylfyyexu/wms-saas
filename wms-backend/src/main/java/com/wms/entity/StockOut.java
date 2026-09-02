package com.wms.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 出库单主表实体，对应 stock_out 表
 *
 * <p><b>库存扣减的唯一入口（D-001，本项目最核心的约束）</b>：
 * 全项目只有 {@code StockOutService.execute()} 调用 {@code InventoryService.deduct()}
 * 来减少 in_stock.quantity。任何其他 Service 都<b>不允许</b>直接改库存数量，
 * 这是防止"多入口改库存导致数据不一致"的关键设计（面试亮点）。
 *
 * <p><b>状态机（与入库单一致）：</b>
 * <pre>
 *   草稿(0) --提交--> 待审核(1) --通过--> 已审核(2) --执行出库--> 已完成(3)
 *                          |--驳回--> 草稿(0)
 * </pre>
 *
 * <p>type（出库类型）见 D-012：SALES销售 / PICK领用 / DAMAGE报损 / TRANSFER调拨。
 * out_no 单号规则：OUT + yyyyMMdd + 4位序号。
 */
@Data
@TableName("stock_out")
public class StockOut {

    /** 雪花 ID，自动填充 */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 租户 ID —— 拦截器自动设置/过滤 */
    private Long tenantId;

    /** 出库单号: OUT + yyyyMMdd + 4位序号，唯一 */
    private String outNo;

    /** 出库仓库 ID（逻辑外键 -> warehouse.id） */
    private Long warehouseId;

    /** 类型: SALES销售 / PICK领用 / DAMAGE报损 / TRANSFER调拨（D-012） */
    private String type;

    /** 状态: 0草稿 1待审核 2已审核 3已完成 4已驳回 */
    private Integer status;

    /** 创建人 ID */
    private Long operatorId;

    /** 审核人 ID */
    private Long auditorId;

    /** 审核时间 */
    private LocalDateTime auditTime;

    /** 备注 */
    private String remark;

    @TableLogic
    private Integer isDeleted;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;
}
