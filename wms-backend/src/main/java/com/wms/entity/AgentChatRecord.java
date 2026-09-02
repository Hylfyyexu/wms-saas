package com.wms.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Agent 会话记录实体，对应 agent_chat_record 表
 *
 * <p><b>与 Redis 记忆的关系（全局开发文档 §7.3）：</b><br>
 * <ul>
 *   <li>Redis（ChatMemoryService）：存最近 20 条热数据，key 为 {@code agent:session:{sessionId}}，
 *       供对话时拼装上下文，快。</li>
 *   <li>本表：存全量消息，用于审计、复盘、以及 Redis 过期后的历史回看。</li>
 * </ul>
 *
 * <p><b>role 取值：</b>{@code user}（用户消息）/ {@code assistant}（AI 回复）/ {@code tool}（工具调用记录）
 */
@Data
@TableName("agent_chat_record")
public class AgentChatRecord {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    private Long tenantId;

    private Long userId;

    /** 会话 ID，与 Redis key 一致 */
    private String sessionId;

    /** 角色: user / assistant / tool */
    private String role;

    private String content;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;
}