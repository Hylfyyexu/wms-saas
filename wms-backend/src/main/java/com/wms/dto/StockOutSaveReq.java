package com.wms.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

/**
 * 出库单保存请求（创建草稿）
 */
@Data
@Schema(description = "出库单保存(创建草稿)请求")
public class StockOutSaveReq {

    @Schema(description = "出库仓库ID", example = "3001")
    @NotNull(message = "出库仓库不能为空")
    private Long warehouseId;

    @Schema(description = "类型: SALES销售/PICK领用/DAMAGE报损/TRANSFER调拨", example = "SALES")
    @NotBlank(message = "出库类型不能为空")
    private String type;

    @Schema(description = "备注")
    private String remark;

    @Schema(description = "明细行（至少1行）")
    @NotEmpty(message = "出库明细不能为空")
    @Valid
    private List<StockOutItemReq> items;
}
