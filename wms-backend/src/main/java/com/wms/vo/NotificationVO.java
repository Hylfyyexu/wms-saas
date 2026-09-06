package com.wms.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 通知视图对象，返回给前端消息中心
 */
@Data
public class NotificationVO {

    /** 通知 ID */
    private Long id;

    /** 类型编码: SYSTEM / STOCK_IN / STOCK_OUT / LOW_STOCK / PICKING */
    private String type;

    /** 类型中文标签，前端直接展示 */
    private String typeLabel;

    /** 标题 */
    private String title;

    /** 正文 */
    private String content;

    /** 关联业务类型，可空 */
    private String refType;

    /** 关联业务 ID，可空 */
    private Long refId;

    /** 是否已读 */
    private Boolean read;

    /** 创建时间 */
    private LocalDateTime createTime;
}
