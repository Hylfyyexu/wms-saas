package com.wms.controller;

import com.wms.annotation.RequireRole;
import com.wms.common.PageResult;
import com.wms.common.Result;
import com.wms.common.RoleCodes;
import com.wms.dto.PageQuery;
import com.wms.dto.ResetPasswordReq;
import com.wms.dto.SysUserSaveReq;
import com.wms.entity.SysRole;
import com.wms.entity.SysUser;
import com.wms.service.SysUserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 账号管理接口（F4，平台管理员 + 租户管理员）
 *
 * <p>越权防线（D-004，面试高频考点）：
 * <ol>
 *   <li><b>入口</b>：类级 {@link RequireRole} 只放行 PLATFORM / TENANT_ADMIN，操作员调不了；</li>
 *   <li><b>数据域</b>：SysUserService 内按管辖域手动拼 tenant_id（白名单表无自动拦截），
 *       租户管理员碰不到别的租户账号；</li>
 *   <li><b>创建角色</b>：后端按操作者角色推断可建角色，不信任前端 roleId（防越权提权）。</li>
 * </ol>
 * userId / roleId 由 JwtFilter 解析 Token 后写入 request attribute。
 */
@Tag(name = "账号管理")
@RestController
@RequestMapping("/api/sys-user")
@RequiredArgsConstructor
@RequireRole({RoleCodes.PLATFORM, RoleCodes.TENANT_ADMIN})
public class SysUserController {

    private final SysUserService sysUserService;

    @Operation(summary = "分页查询管辖域内账号")
    @GetMapping("/page")
    public Result<PageResult<SysUser>> page(
            PageQuery query,
            @RequestAttribute("roleId") Long roleId) {
        return Result.success(sysUserService.page(
                query.getPageNum(), query.getPageSize(), query.getKeyword(), roleId));
    }

    @Operation(summary = "管辖域内可见角色列表（渲染角色列/新建下拉）")
    @GetMapping("/roles")
    public Result<List<SysRole>> roles(@RequestAttribute("roleId") Long roleId) {
        return Result.success(sysUserService.rolesInDomain(roleId));
    }

    @Operation(summary = "新增账号（角色/租户归属由后端推断）")
    @PostMapping
    public Result<Long> create(
            @Valid @RequestBody SysUserSaveReq req,
            @RequestAttribute("roleId") Long roleId) {
        return Result.success(sysUserService.create(req, roleId));
    }

    @Operation(summary = "编辑账号（昵称/状态）")
    @PutMapping
    public Result<Void> update(
            @Valid @RequestBody SysUserSaveReq req,
            @RequestAttribute("userId") Long userId,
            @RequestAttribute("roleId") Long roleId) {
        sysUserService.update(req, userId, roleId);
        return Result.success();
    }

    @Operation(summary = "重置密码")
    @PutMapping("/{id}/password")
    public Result<Void> resetPassword(
            @PathVariable Long id,
            @Valid @RequestBody ResetPasswordReq req,
            @RequestAttribute("roleId") Long roleId) {
        sysUserService.resetPassword(id, req, roleId);
        return Result.success();
    }

    @Operation(summary = "删除账号（逻辑删除，禁止删自己）")
    @DeleteMapping("/{id}")
    public Result<Void> delete(
            @PathVariable Long id,
            @RequestAttribute("userId") Long userId,
            @RequestAttribute("roleId") Long roleId) {
        sysUserService.delete(id, userId, roleId);
        return Result.success();
    }
}
