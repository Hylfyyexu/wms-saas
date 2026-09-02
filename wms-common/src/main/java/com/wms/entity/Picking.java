package com.wms.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 拣货单主表实体，对应 picking 表
 *
 * <p><b>拣货单（D-010 方案A：按订单 1:1）：</b>
 * 一个订单生成一个拣货单，拣货时<b>只操作 frozen_quantity（冻结量），不碰 quantity（D-001）</b>。
 *
 * <p><b>拣货状态机：</b>
 * <pre>
 *   待拣货(0) --开始拣货--> 拣货中(1) --拣货完成--> 已完成(2)
 *                                        (可取消)--> 已取消(3)
 * </pre>
 *
 * <p><b>关键点：</b>
 * <ul>
 *   <li>batch_no（波次号）：一期恒为 NULL，二期做波次聚合时按它合并（D-010 扩展预留）。</li>
 *   <li>finish_time（完成时间）：拣货完成时记录，此时<b>触发自动生成出库单草稿</b>（D-002）。</li>
 *   <li>pick_no 单号：PK + yyyyMMdd + 4位序号。</li>
 * </ul>
 */
@Data
@TableName("picking")
public class Picking {

    /** 雪花 ID，自动填充 */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 租户 ID —— 拦截器自动设置/过滤 */
    private Long tenantId;

    /** 拣货单号: PK + yyyyMMdd + 4位序号 */
    private String pickNo;

    /** 拣货仓库 ID */
    private Long warehouseId;

    /** 波次号，一期恒 NULL（D-010 扩展预留） */
    private String batchNo;

    /** 状态: 0待拣货 1拣货中 2已完成 3已取消 */
    private Integer status;

    /** 拣货人 ID */
    private Long operatorId;

    /** 完成时间，此时触发自动生成出库单（D-002） */
    private LocalDateTime finishTime;

    /** 备注 */
    private String remark;

    @TableLogic
    private Integer isDeleted;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;
}
