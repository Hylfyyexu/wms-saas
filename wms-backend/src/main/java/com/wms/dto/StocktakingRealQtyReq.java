package com.wms.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 录入实盘数量请求（针对盘点单某条明细）
 *
 * <p>录入 real_qty（实盘数），系统自动算 diff = real - book。
 */
@Data
@Schema(description = "录入实盘数量请求")
public class StocktakingRealQtyReq {

    @Schema(description = "盘点明细ID", example = "9001")
    @NotNull(message = "盘点明细ID不能为空")
    private Long itemId;

    @Schema(description = "实盘数量(≥0)", example = "8")
    @NotNull(message = "实盘数量不能为空")
    @Min(value = 0, message = "实盘数量不能为负")
    private Integer realQty;
}
