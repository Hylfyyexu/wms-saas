package com.wms.controller;

import com.wms.annotation.RequireRole;
import com.wms.common.PageResult;
import com.wms.common.Result;
import com.wms.dto.PageQuery;
import com.wms.dto.StatusReq;
import com.wms.dto.TenantSaveReq;
import com.wms.entity.Tenant;
import com.wms.entity.TenantPackage;
import com.wms.service.TenantService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 租户管理接口（F1，仅平台管理员）
 *
 * <p>类级 {@link RequireRole @RequireRole(PLATFORM)}——非平台角色访问一律 403。
 * tenant 表是平台表（租户拦截器白名单），这里天然查全部租户，符合平台语义。
 */
@Tag(name = "租户管理（平台）")
@RestController
@RequestMapping("/api/tenant")
@RequiredArgsConstructor
@RequireRole(com.wms.common.RoleCodes.PLATFORM)
public class TenantController {

    private final TenantService tenantService;

    @Operation(summary = "新增租户（可携带初始租户管理员账号）")
    @PostMapping
    public Result<Long> create(@Valid @RequestBody TenantSaveReq req) {
        return Result.success(tenantService.create(req));
    }

    @Operation(summary = "更新租户")
    @PutMapping
    public Result<Void> update(@Valid @RequestBody TenantSaveReq req) {
        tenantService.update(req);
        return Result.success();
    }

    @Operation(summary = "启停租户")
    @PutMapping("/{id}/status")
    public Result<Void> changeStatus(@PathVariable Long id, @Valid @RequestBody StatusReq req) {
        tenantService.changeStatus(id, req.getStatus());
        return Result.success();
    }

    @Operation(summary = "删除租户（逻辑删除）")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        tenantService.delete(id);
        return Result.success();
    }

    @Operation(summary = "分页查询租户")
    @GetMapping("/page")
    public Result<PageResult<Tenant>> page(PageQuery query) {
        return Result.success(tenantService.page(
                query.getPageNum(), query.getPageSize(), query.getKeyword()));
    }

    @Operation(summary = "租户详情")
    @GetMapping("/{id}")
    public Result<Tenant> get(@PathVariable Long id) {
        return Result.success(tenantService.getById(id));
    }

    @Operation(summary = "启用中的套餐列表（创建/编辑租户时下拉）")
    @GetMapping("/packages")
    public Result<List<TenantPackage>> packages() {
        return Result.success(tenantService.enabledPackages());
    }
}
