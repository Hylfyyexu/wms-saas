package com.wms.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

/**
 * 电商订单导入请求（F14 订单导入，支持手动录入/Excel解析后批量提交）
 *
 * <p><b>字段对应电商订单表：</b>
 * <ul>
 *   <li>orderNo：电商平台原始订单号，全局唯一（uk_order_no），靠它防重复导入。</li>
 *   <li>platform：平台枚举 TAOBAO/JD/PDD/DOUYIN/OTHER（D-009）。</li>
 *   <li>items：至少 1 行商品明细。</li>
 * </ul>
 */
@Data
@Schema(description = "电商订单导入请求")
public class OrderImportReq {

    @Schema(description = "电商平台原始订单号(全局唯一)", example = "T20260902000001")
    @NotBlank(message = "订单号不能为空")
    private String orderNo;

    @Schema(description = "平台: TAOBAO/JD/PDD/DOUYIN/OTHER", example = "TAOBAO")
    @NotBlank(message = "平台不能为空")
    private String platform;

    @Schema(description = "买家姓名", example = "张三")
    private String buyerName;

    @Schema(description = "买家电话")
    private String buyerPhone;

    @Schema(description = "收货地址")
    private String address;

    @Schema(description = "发货仓库ID", example = "3001")
    @NotNull(message = "发货仓库不能为空")
    private Long warehouseId;

    @Schema(description = "备注")
    private String remark;

    @Schema(description = "商品明细（至少1行）")
    @NotEmpty(message = "订单明细不能为空")
    @Valid
    private List<OrderItemReq> items;

    @Data
    @Schema(description = "订单明细行")
    public static class OrderItemReq {

        @Schema(description = "商品ID(SKU)", example = "5001")
        @NotNull(message = "商品ID不能为空")
        private Long goodsId;

        @Schema(description = "购买数量", example = "2")
        @NotNull(message = "购买数量不能为空")
        private Integer quantity;
    }
}
