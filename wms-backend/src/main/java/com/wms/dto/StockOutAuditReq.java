package com.wms.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 出库单审核请求（通过/驳回）
 */
@Data
@Schema(description = "出库单审核请求")
public class StockOutAuditReq {

    @Schema(description = "出库单ID", example = "8001")
    @NotNull(message = "出库单ID不能为空")
    private Long id;

    @Schema(description = "true通过 / false驳回", example = "true")
    @NotNull(message = "审核结果不能为空")
    private Boolean approve;

    @Schema(description = "驳回原因(approve=false时建议填写)")
    private String remark;
}
