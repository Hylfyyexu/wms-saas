package com.wms.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * Agent 对话请求体
 *
 * <p>对应 POST /api/agent/chat 入参。
 * <pre>
 * {
 *   "sessionId": "abc123",     // 会话ID，同会话连续对话（新会话传新的即可）
 *   "message": "查询仓库WH001里SKU001的库存"
 * }
 * </pre>
 */
@Data
@Schema(description = "AI-Agent 对话请求")
public class ChatRequest {

    @Schema(description = "会话ID，同会话连续对话", example = "abc123")
    @NotBlank(message = "sessionId 不能为空")
    private String sessionId;

    @Schema(description = "用户消息", example = "查询仓库WH001里SKU001的库存")
    @NotBlank(message = "message 不能为空")
    private String message;
}