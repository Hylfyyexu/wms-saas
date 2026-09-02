package com.wms.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 实时库存实体，对应 inventory 表
 *
 * <p><b>本项目最核心的表之一。</b>它只存"当前量"，所有变动都留痕到 inventory_log。
 * 关键点：
 * <ul>
 *   <li><b>quantity（在库）</b>：真正可被销售/出库的数量。只有 InventoryService.deduct 能扣（D-001）。</li>
 *   <li><b>frozen_quantity（冻结）</b>：拣货单占用的数量（D-001：拣货只改这个字段，不碰 quantity）。
 *       可用量 = quantity - frozen_quantity。</li>
 *   <li><b>version（乐观锁）</b>：防并发超卖的核心。每次 UPDATE 带 version 条件，
 *       版本号变了说明被别的线程改过，重试或失败。</li>
 *   <li>唯一索引 (tenant_id, warehouse_id, location_id, goods_id)：同一位置同一商品只有一条库存记录。</li>
 * </ul>
 */
@Data
@TableName("inventory")
public class Inventory {

    /** 雪花 ID，自动填充 */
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

    /** 在库数量（唯一入口 deduct 扣减） */
    private Integer quantity;

    /** 冻结数量（拣货占用，freeze/unfreeze 操作） */
    private Integer frozenQuantity;

    /** 乐观锁版本号，防并发超卖 */
    @Version
    private Integer version;

    @TableLogic
    private Integer isDeleted;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;
}
