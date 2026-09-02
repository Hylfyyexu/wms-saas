package com.wms.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 出库单明细行请求
 */
@Data
@Schema(description = "出库单明细行")
public class StockOutItemReq {

    @Schema(description = "商品ID(SKU)", example = "5001")
    @NotNull(message = "商品ID不能为空")
    private Long goodsId;

    @Schema(description = "出库数量", example = "3")
    @NotNull(message = "出库数量不能为空")
    @Min(value = 1, message = "出库数量必须大于0")
    private Integer quantity;

    @Schema(description = "明细备注")
    private String remark;
}
