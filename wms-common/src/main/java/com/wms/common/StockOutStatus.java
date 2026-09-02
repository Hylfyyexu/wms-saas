package com.wms.common;

/**
 * 出库单状态枚举（与入库单一致的状态机）
 *
 * <p><b>为什么出库单独建一个枚举而不是复用 StockInStatus？</b><br>
 * 虽然流转规则相同，但语义上属于不同单据类型，单独枚举便于以后出库单独加规则
 * （比如"已完成出库不可撤回"这类出库特有约束），也避免两类单据的状态概念耦合。
 *
 * <p><b>状态机流转：</b>
 * <pre>
 *   草稿(DRAFT) --提交--> 待审核(PENDING) --通过--> 已审核(APPROVED) --执行出库--> 已完成(DONE)
 *                                |--驳回--> 草稿(DRAFT)
 * </pre>
 */
public enum StockOutStatus {

    DRAFT(0, "草稿"),
    PENDING(1, "待审核"),
    APPROVED(2, "已审核"),
    DONE(3, "已完成"),
    REJECTED(4, "已驳回");

    private final int code;
    private final String desc;

    StockOutStatus(int code, String desc) {
        this.code = code;
        this.desc = desc;
    }

    public int getCode() {
        return code;
    }

    public String getDesc() {
        return desc;
    }

    public static StockOutStatus fromCode(int code) {
        for (StockOutStatus s : values()) {
            if (s.code == code) {
                return s;
            }
        }
        throw new BizException(400, "非法的出库单状态: " + code);
    }

    /**
     * 状态机合法流转校验：防止非法跳转（面试亮点）。
     */
    public boolean canTransitTo(StockOutStatus target) {
        switch (this) {
            case DRAFT:
                return target == PENDING;
            case PENDING:
                return target == APPROVED || target == DRAFT; // 驳回回草稿
            case APPROVED:
                return target == DONE;
            default:
                return false; // DONE 终态
        }
    }
}
