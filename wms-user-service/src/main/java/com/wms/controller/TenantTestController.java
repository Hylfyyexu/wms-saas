package com.wms.controller;

import com.wms.annotation.RequireRole;
import com.wms.common.RoleCodes;
import com.wms.common.Result;
import com.wms.service.TenantService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 租户测试接口（STEP-21 开发期临时，验证 D-005 到期禁用逻辑）
 *
 * <p>正式禁用逻辑由 {@code TenantExpireScheduler} 每日 01:00 自动跑，本接口供开发期手动触发，
 * 验证「过期租户被禁用、未过期/平台不受影响」的判定是否正确。上线前可删（或加 @Profile("dev")）。
 */
@Slf4j
@Tag(name = "租户测试（STEP-21临时）")
@RestController
@RequestMapping("/api/test/tenant")
@RequiredArgsConstructor
@RequireRole(RoleCodes.PLATFORM)
public class TenantTestController {

    private final TenantService tenantService;

    @Operation(summary = "手动触发到期租户禁用（D-005 验证用）")
    @PostMapping("/disable-expired")
    public Result<Object> disableExpired() {
        int n = tenantService.disableExpiredTenants();
        return Result.success(java.util.Map.of("disabledCount", n));
    }
}
