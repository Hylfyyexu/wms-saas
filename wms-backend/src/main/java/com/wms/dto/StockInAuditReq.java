package com.wms.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 入库单审核请求
 *
 * <p>审核动作：通过(approve=true) 或 驳回(approve=false)。
 * <ul>
 *   <li>通过：状态 待审核(1) -> 已审核(2)，记审核人/审核时间。</li>
 *   <li>驳回：状态 待审核(1) -> 草稿(0)，需填驳回原因 remark。</li>
 * </ul>
 */
@Data
@Schema(description = "入库单审核请求")
public class StockInAuditReq {

    @Schema(description = "入库单ID", example = "7001")
    @NotNull(message = "入库单ID不能为空")
    private Long id;

    @Schema(description = "true通过 / false驳回", example = "true")
    @NotNull(message = "审核结果不能为空")
    private Boolean approve;

    @Schema(description = "驳回原因(approve=false时建议填写)")
    private String remark;
}
