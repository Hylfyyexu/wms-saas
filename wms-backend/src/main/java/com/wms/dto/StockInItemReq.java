package com.wms.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 入库单明细行请求（保存/提交草稿时携带）
 *
 * <p>一个入库单可包含多行 SKU，这里定义单行内容。
 * 校验：goodsId 必填、quantity 必须 ≥1。
 */
@Data
@Schema(description = "入库单明细行")
public class StockInItemReq {

    @Schema(description = "商品ID(SKU)", example = "5001")
    @NotNull(message = "商品ID不能为空")
    private Long goodsId;

    @Schema(description = "入库数量", example = "10")
    @NotNull(message = "入库数量不能为空")
    @Min(value = 1, message = "入库数量必须大于0")
    private Integer quantity;

    @Schema(description = "明细备注")
    private String remark;
}
