package com.wms.util;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;

/**
 * 雪花 ID 生成器
 *
 * <p>本项目主键统一用雪花 ID（Mybatis-Plus 的 IdType.ASSIGN_ID 已在实体上配置）。
 * 这个工具类提供<b>手动获取雪花 ID</b>的能力——场景：生成业务单号需要 ID、或某些
 * 无法依赖自动填充的地方。
 *
 * <p><b>为什么用雪花 ID 而不是数据库自增？</b>
 * <ul>
 *   <li>分布式环境下无单点依赖（不靠数据库 sequence）。</li>
 *   <li>趋势递增，索引友好。</li>
 *   <li>全局唯一，方便未来分库分表。</li>
 * </ul>
 */
public class SnowflakeIdGenerator {

    private SnowflakeIdGenerator() {
    }

    /** 生成一个雪花 ID（Mybatis-Plus 内置，线程安全） */
    public static long nextId() {
        return IdWorker.getId();
    }
}
