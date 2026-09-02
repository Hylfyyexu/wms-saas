package com.wms.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 商品 SKU 新增/更新请求
 *
 * <p>safety_stock 是 Agent 补货判断的核心字段，允许为 0（表示不设安全库存）。
 */
@Data
@Schema(description = "商品SKU新增/更新请求")
public class GoodsSaveReq {

    @Schema(description = "商品ID，更新时必传，新增为空")
    private Long id;

    @Schema(description = "SKU编码，租户内唯一", example = "SKU1001")
    @NotBlank(message = "SKU编码不能为空")
    private String skuCode;

    @Schema(description = "商品名称", example = "红富士苹果")
    @NotBlank(message = "商品名称不能为空")
    private String name;

    @Schema(description = "条形码")
    private String barcode;

    @Schema(description = "规格型号", example = "5kg/箱")
    private String spec;

    @Schema(description = "计量单位", example = "箱")
    @NotBlank(message = "计量单位不能为空")
    private String unit;

    @Schema(description = "商品图片URL")
    private String image;

    @Schema(description = "安全库存阈值，库存低于此值触发Agent补货建议", example = "20")
    private Integer safetyStock;

    @Schema(description = "状态: 1上架 0下架", example = "1")
    @NotNull(message = "商品状态不能为空")
    private Integer status;
}
