package com.wms.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 库位新增/更新请求
 *
 * <p>warehouse_id 必须属于当前租户（Service 层校验），防止把库位挂到别家仓库下。
 */
@Data
@Schema(description = "库位新增/更新请求")
public class LocationSaveReq {

    @Schema(description = "库位ID，更新时必传，新增为空")
    private Long id;

    @Schema(description = "所属仓库ID（必须属于当前租户）")
    @NotNull(message = "所属仓库不能为空")
    private Long warehouseId;

    @Schema(description = "库位编码，仓库内唯一", example = "A-01-01")
    @NotBlank(message = "库位编码不能为空")
    private String locationCode;

    @Schema(description = "类型: 1收货区 2存储区 3拣货区 4发货区", example = "2")
    @NotNull(message = "库位类型不能为空")
    private Integer type;

    @Schema(description = "状态: 1启用 0停用", example = "1")
    private Integer status;

    @Schema(description = "拣货坐标 X（栅格列），波次拣货路径规划用，默认 0", example = "2")
    private Integer coorX;

    @Schema(description = "拣货坐标 Y（栅格行），波次拣货路径规划用，默认 0", example = "1")
    private Integer coorY;
}
