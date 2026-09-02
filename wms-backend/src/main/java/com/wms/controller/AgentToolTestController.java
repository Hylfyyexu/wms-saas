package com.wms.controller;

import com.wms.agent.ToolExecutor;
import com.wms.common.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

/**
 * Agent 工具直测接口（STEP-20 开发期临时，验证 ToolExecutor 新增工具）
 *
 * <p>绕过 DeepSeek 大模型，直接以当前登录租户身份执行某个工具，
 * 用于验证「工具名 → 执行 → 返回 JSON」链路与租户隔离是否符合预期。
 * 前端 Agent 对话页走的是正式链路 {@code POST /api/agent/chat}（含 LLM 编排），本接口只做开发验证。
 *
 * <p>用法：{@code POST /api/test/agent-tool/execute?tool=get_low_stock_skus}
 * <br>带参数：{@code POST /api/test/agent-tool/execute?tool=query_inventory_log&arguments={"days":30}}
 */
@Slf4j
@Tag(name = "Agent 工具直测（STEP-20临时）")
@RestController
@RequestMapping("/api/test/agent-tool")
@RequiredArgsConstructor
public class AgentToolTestController {

    private final ToolExecutor toolExecutor;

    @Operation(summary = "直接执行 Agent 工具")
    @PostMapping("/execute")
    public Result<Object> execute(@RequestParam String tool,
                                  @RequestParam(required = false) String arguments) {
        String result = toolExecutor.execute(tool, arguments);
        return Result.success(result);
    }
}
