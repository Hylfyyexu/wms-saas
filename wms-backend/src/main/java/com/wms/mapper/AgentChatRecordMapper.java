package com.wms.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.wms.entity.AgentChatRecord;
import org.apache.ibatis.annotations.Mapper;

/**
 * Agent 会话记录 Mapper
 *
 * <p>带 tenant_id，会走 @TenantLineInnerInterceptor 自动租户隔离（防止跨租户读会话历史）。
 */
@Mapper
public interface AgentChatRecordMapper extends BaseMapper<AgentChatRecord> {
}