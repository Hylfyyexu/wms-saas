package com.wms.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Agent 对话响应体
 *
 * <p>返回给前端的内容 + 工具调用轨迹（可选，用于调试/展示 Agent 做了什么）。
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
}