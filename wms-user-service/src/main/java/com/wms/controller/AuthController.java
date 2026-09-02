package com.wms.controller;

import com.wms.common.Result;
import com.wms.dto.LoginRequest;
import com.wms.service.AuthService;
import com.wms.vo.LoginResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 认证接口
 *
 * <p>只负责登录。登出在一期 JWT 无状态模式下只需前端丢弃 Token 即可，
 * 后端无需专门接口（若需强制失效可引入 Redis 黑名单，二期考虑）。
 */
@Tag(name = "认证接口")
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    /**
     * 登录
     * POST /api/auth/login
     * body: {"username":"admin","password":"123456"}
     * 返回: {"code":200,"message":"success","data":{"token":"...","roleCode":"PLATFORM",...}}
     */
    @Operation(summary = "登录")
    @PostMapping("/login")
    public Result<LoginResponse> login(@Valid @RequestBody LoginRequest req) {
        return Result.success(authService.login(req));
    }
}
