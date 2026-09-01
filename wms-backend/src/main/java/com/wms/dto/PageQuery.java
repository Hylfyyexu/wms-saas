package com.wms.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 通用分页查询参数
 *
 * <p>所有列表接口都继承它，统一分页体验。
 * <ul>
 *   <li>pageNum/pageSize：页码和每页条数，带默认值（1 / 10）。</li>
 *   <li>keyword：可选关键字，各 Service 决定按哪个字段模糊匹配。</li>
 * </ul>
 */
@Data
public class PageQuery {

    @Schema(description = "页码，从1开始", example = "1")
    private Integer pageNum = 1;

    @Schema(description = "每页条数", example = "10")
    private Integer pageSize = 10;

    @Schema(description = "关键字（各接口按需模糊匹配）")
    private String keyword;
}
