package com.wms.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 仓库新增/更新请求
 *
 * <p>新增时 id 为空，更新时带 id。
 * 参数校验用 Jakarta Validation 注解，校验失败由 GlobalExceptionHandler 统一处理。
 */
@Data
@Schema(description = "仓库新增/更新请求")
public class WarehouseSaveReq {

    @Schema(description = "仓库ID，更新时必传，新增为空")
    private Long id;

    @Schema(description = "仓库编码，租户内唯一", example = "WH001")
    @NotBlank(message = "仓库编码不能为空")
    private String warehouseCode;

    @Schema(description = "仓库名称", example = "广州中心仓")
    @NotBlank(message = "仓库名称不能为空")
    private String name;

    @Schema(description = "类型: 1中心仓 2前置仓", example = "1")
    @NotNull(message = "仓库类型不能为空")
    private Integer type;

    @Schema(description = "仓库地址")
    private String address;

    @Schema(description = "状态: 1启用 0停用", example = "1")
    private Integer status;
}
