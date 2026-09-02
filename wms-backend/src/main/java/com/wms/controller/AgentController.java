package com.wms.controller;

import com.wms.agent.AgentService;
import com.wms.annotation.RequirePackage;
import com.wms.common.PermissionCodes;
import com.wms.common.Result;
import com.wms.dto.ChatRequest;
import com.wms.vo.ChatResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * AI-Agent 对话接口（M5 / STEP-11）
 *
 * <p><b>套餐控制（D-003）：</b>标注 {@code @RequirePackage(AI_AGENT)}，仅高级版租户可用。
 * 基础版租户调用会返回 403「当前套餐不支持此功能」——这一步同时验证了 STEP-10 的权限切面
 * 在真实业务接口上的生效。
 *
 * <p><b>接口：</b>POST /api/agent/chat
 * <pre>
 *   body: {"sessionId":"abc123","message":"查询仓库WH001里SKU001的库存"}
 * </pre>
 */
@Tag(name = "AI-Agent 智能助手")
@RestController
@RequestMapping("/api/agent")
@RequiredArgsConstructor
@RequirePackage(PermissionCodes.AI_AGENT) // D-003: 仅高级版租户可用
public class AgentController {

    private final AgentService agentService;

    @Operation(summary = "AI-Agent 对话")
    @PostMapping("/chat")
    public Result<ChatResponse> chat(@Valid @RequestBody ChatRequest req) {
        return Result.success(agentService.chat(req));
    }
}