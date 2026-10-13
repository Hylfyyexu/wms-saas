package com.wms.controller;

import com.wms.agent.AiUsageService;
import com.wms.agent.AgentService;
import com.wms.annotation.RequirePackage;
import com.wms.common.PermissionCodes;
import com.wms.common.Result;
import com.wms.dto.ChatRequest;
import com.wms.dto.ConfirmRequest;
import com.wms.vo.ChatResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * AI-Agent 对话接口（M5 / STEP-11）
 *
 * <p><b>套餐控制（D-003）：</b>标注 {@code @RequirePackage(AI_AGENT)}，仅高级版租户可用。
 * 基础版租户调用会返回 403「当前套餐不支持此功能」。
 *
 * <p><b>接口：</b>
 * <pre>
 *   POST /api/agent/chat     对话
 *     body: {"sessionId":"abc123","message":"查询仓库WH001里SKU001的库存"}
 *
 *   POST /api/agent/confirm  确认高危写操作（W1）
 *     body: {"confirmToken":"9f2c...","sessionId":"abc123"}
 *
 *   GET  /api/agent/usage    本月 AI 用量与配额（W2）
 * </pre>
 *
 * <p><b>写操作安全闸门（W1）：</b>对话中若模型发起 create_stock_in / create_stock_out，
 * {@code /chat} 的响应会带上 {@code pendingConfirm}（含操作预览与一次性令牌），
 * 此时**数据尚未落库**。用户在前端确认后调用 {@code /confirm} 才真正执行，令牌 5 分钟有效且只能消费一次。
 *
 * <p><b>成本治理（W2）：</b>每次调用记录 prompt/completion token 并按租户累加，
 * 超出月度配额时 {@code /chat} 直接拒绝（不发起真实调用，不产生费用）。
 */
@Tag(name = "AI-Agent 智能助手")
@RestController
@RequestMapping("/api/agent")
@RequiredArgsConstructor
@RequirePackage(PermissionCodes.AI_AGENT) // D-003: 仅高级版租户可用
public class AgentController {

    private final AgentService agentService;
    private final AiUsageService aiUsageService;

    @Operation(summary = "AI-Agent 对话")
    @PostMapping("/chat")
    public Result<ChatResponse> chat(@Valid @RequestBody ChatRequest req) {
        return Result.success(agentService.chat(req));
    }

    @Operation(summary = "确认执行高危写操作（二次确认闸门）",
            description = "对话响应中 pendingConfirm 非空时调用。令牌一次性消费，5 分钟有效，重复提交会返回失效提示。")
    @PostMapping("/confirm")
    public Result<String> confirm(@Valid @RequestBody ConfirmRequest req) {
        return Result.success(agentService.confirm(req.getConfirmToken()));
    }

    @Operation(summary = "查询本月 AI 用量与配额",
            description = "返回本月已用 token、配额上限、剩余量与预估成本，供前端展示成本水位。")
    @GetMapping("/usage")
    public Result<Map<String, Object>> usage() {
        return Result.success(aiUsageService.summary());
    }
}
