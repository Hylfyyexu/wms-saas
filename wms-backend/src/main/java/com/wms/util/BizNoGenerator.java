package com.wms.util;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 业务单号生成器
 *
 * <p>规则（开发铁律第 3 条）：<b>前缀 + yyyyMMdd + 4位序号</b>，例如：
 * <ul>
 *   <li>入库单：IN202609020001</li>
 *   <li>出库单：OUT202609020001</li>
 *   <li>盘点单：STCK202609020001</li>
 * </ul>
 *
 * <p>实现细节：
 * <ul>
 *   <li>AtomicInteger 做序号，保证并发下序号不重复。</li>
 *   <li>每天零点序号重置（按日期判断）。</li>
 *   <li>注意：这是<b>应用内单机序号</b>。若将来多实例部署，序号可能冲突，
 *       需要改 Redis 分布式序号（二期考虑）。一期单实例足够。</li>
 * </ul>
 */
public class BizNoGenerator {

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final AtomicInteger SEQ = new AtomicInteger(0);
    /** 记录当前序号对应的日期，跨天重置 */
    private static volatile String currentDay = LocalDateTime.now().format(DATE_FMT);

    private BizNoGenerator() {
    }

    /**
     * 生成业务单号
     *
     * @param prefix 单号前缀，如 IN / OUT / STCK
     * @return 完整单号
     */
    public static synchronized String generate(String prefix) {
        String today = LocalDateTime.now().format(DATE_FMT);
        // 跨天则重置序号
        if (!today.equals(currentDay)) {
            currentDay = today;
            SEQ.set(0);
        }
        int seq = SEQ.incrementAndGet();
        return prefix + today + String.format("%04d", seq);
    }
}
