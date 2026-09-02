package com.wms.util;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

/**
 * 业务单号生成器
 *
 * <p>规则（开发铁律第 3 条）：<b>前缀 + yyyyMMdd + 4位序号</b>，例如：
 * <ul>
 *   <li>入库单：IN202609020001</li>
 *   <li>出库单：OUT202609020001</li>
 *   <li>盘点单：TK202609020001</li>
 *   <li>拣货单：PK202609020001</li>
 * </ul>
 *
 * <p><b>关键坑（已修复）：序号跨重启会归零。</b><br>
 * 内存 AtomicInteger 在应用重启后从 1 重新计数，会撞上数据库里当天已存在的单号
 * （唯一索引 uk_xxx 冲突 → DuplicateKeyException）。所以提供了 {@link #generateUnique}：
 * 生成后若发现单号已占用（传入 isOccupied 判断），自动递增序号重试，直到拿到不冲突的单号。
 * 这是保证单号全局唯一的兜底（比靠内存序号更可靠）。
 */
public class BizNoGenerator {

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final AtomicInteger SEQ = new AtomicInteger(0);
    /** 记录当前序号对应的日期，跨天重置 */
    private static volatile String currentDay = LocalDateTime.now().format(DATE_FMT);
    /** 生成失败最大重试次数，避免死循环 */
    private static final int MAX_RETRY = 100000;

    private BizNoGenerator() {
    }

    /**
     * 生成业务单号（不带唯一性校验，直接按内存序号递增）。
     * 仅用于不依赖数据库唯一性的场景；业务单据请用 {@link #generateUnique}。
     */
    public static synchronized String generate(String prefix) {
        return build(prefix);
    }

    /**
     * 生成业务单号，并保证不与已有单号冲突。
     *
     * @param prefix     单号前缀，如 IN / OUT / TK / PK
     * @param isOccupied 判断该单号是否已被占用（通常查对应表是否存在），返回 true 表示已占用
     * @return 唯一且未被占用的单号
     */
    public static synchronized String generateUnique(String prefix, Predicate<String> isOccupied) {
        for (int i = 0; i < MAX_RETRY; i++) {
            String no = build(prefix);
            if (isOccupied == null || !isOccupied.test(no)) {
                return no;
            }
            // 已占用，继续递增序号重试（build 内部已 incrementAndGet）
        }
        throw new IllegalStateException("生成业务单号失败：重试次数过多");
    }

    /** 内部构建单号（内存序号 +1，跨天重置） */
    private static String build(String prefix) {
        String today = LocalDateTime.now().format(DATE_FMT);
        if (!today.equals(currentDay)) {
            currentDay = today;
            SEQ.set(0);
        }
        int seq = SEQ.incrementAndGet();
        return prefix + today + String.format("%04d", seq);
    }
}
