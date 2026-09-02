package com.wms.common;

import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 分页返回体
 *
 * <p>配合 Result 使用，Mybatis-Plus 的 Page 对象转成这个再返回给前端，
 * 前端统一读 data.records（列表）和 data.total（总数）。
 */
@Data
public class PageResult<T> implements Serializable {

    private long total;
    private List<T> records;

    public PageResult() {
    }

    public PageResult(long total, List<T> records) {
        this.total = total;
        this.records = records;
    }

    public static <T> PageResult<T> of(long total, List<T> records) {
        return new PageResult<>(total, records);
    }
}
