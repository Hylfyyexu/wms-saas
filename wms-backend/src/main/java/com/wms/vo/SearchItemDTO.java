package com.wms.vo;

import lombok.Data;

/**
 * 全局搜索单条命中
 */
@Data
public class SearchItemDTO {

    /** 业务主键 ID */
    private Long id;

    /** 主标题（如仓库名 / 商品名 / 订单号 / 库位编码） */
    private String title;

    /** 副标题（如编码 / 规格 / 买家 / 仓库） */
    private String subtitle;
}
