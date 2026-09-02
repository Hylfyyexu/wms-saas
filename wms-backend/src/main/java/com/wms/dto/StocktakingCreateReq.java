package com.wms.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 创建盘点单请求（草稿）
 *
 * <p>只需选仓库。发起盘点后系统自动扫描该仓库所有有库存的(库位,SKU)生成明细并锁定账面数。
 */
@Data
@Schema(description = "创建盘点单(草稿)请求")
public class StocktakingCreateReq {

    @Schema(description = "盘点仓库ID", example = "3001")
    @NotNull(message = "盘点仓库不能为空")
    private Long warehouseId;

    @Schema(description = "备注")
    private String remark;
}
