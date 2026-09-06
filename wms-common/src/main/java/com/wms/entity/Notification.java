package com.wms.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 通知实体，对应 notification 表
 *
 * <p>用户维度的消息中心数据。
 * <ul>
 *   <li><b>tenant_id</b>：业务表，走租户拦截器自动隔离（不在白名单）。</li>
 *   <li><b>user_id</b>：收件人。同一租户内不同账号看各自的通知，
 *       所以 Service 层在拦截器之外再手动按 user_id 过滤，防止 A 账号读到 B 账号的通知。</li>
 *   <li><b>is_read</b>：0未读 1已读（不用 read 命名，避免与 SQL 保留字冲突）。</li>
 *   <li>ref_type / ref_id：可选的业务关联，前端点击通知可跳转到对应模块。</li>
 * </ul>
 */
@Data
@TableName("notification")
public class Notification {

    /** 雪花 ID，自动填充 */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 租户 ID —— 拦截器自动设置/过滤 */
    private Long tenantId;

    /** 收件人用户 ID，逻辑外键 -> sys_user.id */
    private Long userId;

    /** 类型: SYSTEM系统 / STOCK_IN入库 / STOCK_OUT出库 / LOW_STOCK库存预警 / PICKING拣货 */
    private String type;

    /** 通知标题 */
    private String title;

    /** 通知正文 */
    private String content;

    /** 关联业务类型: WAREHOUSE/GOODS/INVENTORY/ORDER 等，用于点击跳转 */
    private String refType;

    /** 关联业务 ID */
    private Long refId;

    /** 是否已读: 0未读 1已读 */
    private Integer isRead;

    /** 逻辑删除 */
    @TableLogic
    private Integer isDeleted;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;
}
