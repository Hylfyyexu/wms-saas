package com.wms.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Agent 对话响应体
 *
 * <p>返回给前端的内容 + 工具调用轨迹（调试用）+ 待确认写操作（W1）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "AI-Agent 对话响应")
public class ChatResponse {

    @Schema(description = "AI 的文本回复")
    private String reply;

    @Schema(description = "本次对话是否调用了工具（true=有工具调用链路）")
    private Boolean usedTools;

    @Schema(description = "工具调用轨迹，形如 [查询库存→生成入库单]（调试用）")
    private String toolTrace;

    /**
     * 待用户确认的写操作（W1）。
     *
     * <p>非空表示：模型想执行一个会修改库存数据的操作，但系统**没有落库**，
     * 而是挂起等待用户在界面上确认。前端应展示 {@code preview} 并提供确认/取消按钮，
     * 确认时把 {@code token} 提交到 POST /api/agent/confirm。
     *
     * <p>为 null 表示本次对话没有待确认操作（纯查询，或没有工具调用）。
     */
    @Schema(description = "待确认的写操作；非空时前端需展示预览并请用户确认")
    private PendingConfirm pendingConfirm;

    /** 兼容原有 3 参数构造（既有调用方与测试） */
    public ChatResponse(String reply, Boolean usedTools, String toolTrace) {
        this.reply = reply;
        this.usedTools = usedTools;
        this.toolTrace = toolTrace;
        this.pendingConfirm = null;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Schema(description = "待确认的写操作")
    public static class PendingConfirm {

        @Schema(description = "一次性确认令牌，5 分钟有效，只能消费一次")
        private String token;

        @Schema(description = "工具名，如 create_stock_out")
        private String toolName;

        @Schema(description = "中文操作预览，如「在仓库 WH001 创建出库单（销售出库），共 1 项明细：苹果(SKU001) × 20」")
        private String preview;

        @Schema(description = "有效期（秒）")
        private Integer expiresInSeconds;
    }
}
