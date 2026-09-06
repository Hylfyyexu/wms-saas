package com.wms.controller;

import com.wms.common.Result;
import com.wms.service.SearchService;
import com.wms.vo.SearchGroupDTO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 全局搜索接口
 *
 * <p>供前端 ⌘K 命令面板调用，跨仓库/商品/订单/库位模糊搜索。
 * 所有查询走业务表，租户隔离由拦截器自动处理。
 */
@Tag(name = "全局搜索")
@RestController
@RequestMapping("/api/search")
@RequiredArgsConstructor
public class SearchController {

    private final SearchService searchService;

    @Operation(summary = "全局搜索")
    @GetMapping
    public Result<List<SearchGroupDTO>> search(@RequestParam("keyword") String keyword) {
        return Result.success(searchService.search(keyword));
    }
}
