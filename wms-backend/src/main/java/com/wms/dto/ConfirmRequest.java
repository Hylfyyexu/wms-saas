package com.wms.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * 高危写操作确认请求（W1）
 *
 * <p>对应 POST /api/agent/confirm。Agent 对话中若模型发起写操作，
 * 响应里会带上 {@code confirmToken} 与操作预览，用户在前端确认后用本请求体回传令牌。
 *
 * <pre>
 * { "confirmToken": "9f2c...", "sessionId": "abc123" }
 * </pre>
 */
@Data
@Schema(description = "写操作二次确认请求")
public class ConfirmRequest {

    @Schema(description = "待确认操作令牌，来自对话响应中的 confirmToken")
    @NotBlank(message = "confirmToken 不能为空")
    private String confirmToken;

    @Schema(description = "会话ID，用于把确认结果写回该会话记忆", example = "abc123")
    private String sessionId;
}
