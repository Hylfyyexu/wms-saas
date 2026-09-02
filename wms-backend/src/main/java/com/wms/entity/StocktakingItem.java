package com.wms.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 盘点单明细实体，对应 stocktaking_item 表
 *
 * <p><b>三种数量（盘点核心）：</b>
 * <ul>
 *   <li><b>book_qty（账面数）</b>：发起盘点那一刻系统锁定的库存数量（之后即使库存变了也不受影响）。</li>
 *   <li><b>real_qty（实盘数）</b>：员工实际清点出的数量，录入阶段填写。</li>
 *   <li><b>diff_qty（差异数）</b> = real_qty - book_qty。盘盈（正）/ 盘亏（负）/ 无差异（0）。</li>
 * </ul>
 *
 * <p>location_id 记录盘点到哪个库位（可空：按商品盘点时不指定库位，按 warehouse+goods 汇总）。
 * 一期发起盘点时按"该仓库每个有库存的(库位,SKU)"生成明细，所以通常带 location_id，便于精确修正。
 */
@Data
@TableName("stocktaking_item")
public class StocktakingItem {

    /** 雪花 ID，自动填充 */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 租户 ID —— 拦截器自动设置/过滤 */
    private Long tenantId;

    /** 盘点单 ID，逻辑外键 -> stocktaking.id */
    private Long stocktakingId;

    /** 商品 ID */
    private Long goodsId;

    /** 库位 ID（可空） */
    private Long locationId;

    /** 账面数量（发起盘点时锁定） */
    private Integer bookQty;

    /** 实盘数量 */
    private Integer realQty;

    /** 差异数量 = 实盘 - 账面 */
    private Integer diffQty;

    @TableLogic
    private Integer isDeleted;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;
}
