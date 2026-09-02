package com.wms.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

/**
 * 入库单保存请求（创建草稿）
 *
 * <p>一期入库单生命周期：创建草稿 → 提交 → 审核 → 执行入库。
 * 本 DTO 用于<b>创建草稿</b>（含单头 warehouse/source/remark + 多行明细 items）。
 *
 * <p>校验说明：
 * <ul>
 *   <li>warehouseId 必填：入到哪个仓库。</li>
 *   <li>source 必填：来源枚举 PURCHASE/RETURN/TRANSFER/OTHER（D-011）。</li>
 *   <li>source=OTHER 时 remark 必填（业务上"其他"来源必须说明来由）。</li>
 *   <li>items 至少 1 行，且每行经 @Valid 递归校验。</li>
 * </ul>
 */
@Data
@Schema(description = "入库单保存(创建草稿)请求")
public class StockInSaveReq {

    @Schema(description = "入库仓库ID", example = "3001")
    @NotNull(message = "入库仓库不能为空")
    private Long warehouseId;

    @Schema(description = "来源: PURCHASE采购/RETURN退货/TRANSFER调拨/OTHER其他", example = "PURCHASE")
    @NotBlank(message = "入库来源不能为空")
    private String source;

    @Schema(description = "备注(source=OTHER时必填)")
    private String remark;

    @Schema(description = "明细行（至少1行）")
    @NotEmpty(message = "入库明细不能为空")
    @Valid
    private List<StockInItemReq> items;
}
