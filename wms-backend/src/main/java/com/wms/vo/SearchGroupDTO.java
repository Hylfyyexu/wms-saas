package com.wms.vo;

import lombok.Data;

import java.util.List;

/**
 * 全局搜索分组结果（按模块聚合，方便命令面板分区展示）
 */
@Data
public class SearchGroupDTO {

    /** 分组编码: WAREHOUSE / GOODS / ORDER / LOCATION */
    private String category;

    /** 分组中文标签: 仓库 / 商品 / 订单 / 库位 */
    private String label;

    /** 点击后前端跳转的路由 */
    private String route;

    /** 该分组下的命中项 */
    private List<SearchItemDTO> items;
}
