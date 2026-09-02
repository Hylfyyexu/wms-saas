package com.wms.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 电商订单主表实体，对应 wms_order 表
 *
 * <p><b>订单生命周期（D-002 链路起点）：</b>
 * <pre>
 *   待拣货(0) --生成拣货单--> 拣货中(1) --拣货完成--> 已拣货(2) --出库单审核/执行--> 已发货(3)
 *                                                                  (中途可)--> 已取消(4)
 * </pre>
 *
 * <p>关键点：
 * <ul>
 *   <li><b>platform（平台）</b>见 D-009：TAOBAO / JD / PDD / DOUYIN / OTHER。</li>
 *   <li><b>order_no 全局唯一</b>（uk_order_no）：不同平台订单号不会重复，靠它防重复导入。</li>
 *   <li>一期只做到"生成拣货单并拣货完成"，发货状态由出库单审核/执行后联动（二期可细化）。</li>
 * </ul>
 */
@Data
@TableName("wms_order")
public class WmsOrder {

    /** 雪花 ID，自动填充 */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 租户 ID —— 拦截器自动设置/过滤 */
    private Long tenantId;

    /** 订单号，全局唯一（不同平台订单号不会重复） */
    private String orderNo;

    /** 平台: TAOBAO淘宝 / JD京东 / PDD拼多多 / DOUYIN抖音 / OTHER其他（D-009） */
    private String platform;

    /** 买家姓名 */
    private String buyerName;

    /** 买家电话 */
    private String buyerPhone;

    /** 收货地址 */
    private String address;

    /** 发货仓库 ID */
    private Long warehouseId;

    /** 状态: 0待拣货 1拣货中 2已拣货 3已发货 4已取消 */
    private Integer status;

    /** 备注 */
    private String remark;

    @TableLogic
    private Integer isDeleted;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;
}
