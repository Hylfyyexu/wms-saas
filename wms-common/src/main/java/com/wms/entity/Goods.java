package com.wms.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 商品 SKU 实体，对应 goods 表
 *
 * <p>SKU = Stock Keeping Unit（库存量单位），即"一种具体商品"。比如"红富士苹果 5kg 装"是一个 SKU。
 * 关键点：
 * <ul>
 *   <li><b>safety_stock（安全库存）</b>：本项目 AI-Agent 补货判断的核心字段（D-014 关联）。
 *       当库存低于 safety_stock 时，Agent 会给出补货建议。seed 数据里特意让部分 SKU 低于安全库存，用于测试。</li>
 *   <li>sku_code 租户内唯一（uk_tenant_sku 索引）。</li>
 *   <li>status: 1上架 0下架，下架的 SKU 不能再出库。</li>
 * </ul>
 */
@Data
@TableName("goods")
public class Goods {

    /** 雪花 ID，自动填充 */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 租户 ID —— 拦截器自动设置/过滤 */
    private Long tenantId;

    /** SKU 编码，租户内唯一 */
    private String skuCode;

    /** 商品名称 */
    private String name;

    /** 条形码 */
    private String barcode;

    /** 规格型号 */
    private String spec;

    /** 计量单位，如 件/箱/瓶 */
    private String unit;

    /** 商品图片 URL */
    private String image;

    /** 【核心】安全库存阈值，库存低于此值触发 Agent 补货建议 */
    private Integer safetyStock;

    /** 状态: 1上架 0下架 */
    private Integer status;

    @TableLogic
    private Integer isDeleted;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;
}
