package com.wms.common;

/**
 * 入库单状态枚举（F11 状态机）
 *
 * <p><b>为什么用枚举而不是直接写魔法数字？</b><br>
 * 状态是一个有业务含义的领域概念，用枚举集中定义 + 提供合法性校验，
 * 避免在 Service 里到处写裸的 0/1/2/3 数字（可读性差、容易拼错）。
 *
 * <p><b>状态机流转（方向校验）：</b>
 * <pre>
 *   草稿(DRAFT) --提交--> 待审核(PENDING) --审核通过--> 已审核(APPROVED) --执行入库--> 已完成(DONE)
 *                                |--驳回--> 草稿(DRAFT)
 * </pre>
 *
 * <p>canTransitTo() 是「状态机驱动」面试亮点的核心：显式定义哪些跳转合法，
 * 非法跳转（如草稿直接执行入库、待审核直接完成）直接拦截。
 */
public enum StockInStatus {

    /** 草稿：可编辑、可提交、可删除 */
    DRAFT(0, "草稿"),
    /** 待审核：已提交，等管理员审核 */
    PENDING(1, "待审核"),
    /** 已审核：审核通过，可执行入库 */
    APPROVED(2, "已审核"),
    /** 已完成：已执行入库，库存已增加 */
    DONE(3, "已完成"),
    /** 已驳回：审核被拒，回退到草稿 */
    REJECTED(4, "已驳回");

    private final int code;
    private final String desc;

    StockInStatus(int code, String desc) {
        this.code = code;
        this.desc = desc;
    }

    public int getCode() {
        return code;
    }

    public String getDesc() {
        return desc;
    }

    /**
     * 根据 code 查枚举，找不到抛 BizException。
     * 防止前端传一个非法状态数字，落到数据库脏数据。
     */
    public static StockInStatus fromCode(int code) {
        for (StockInStatus s : values()) {
            if (s.code == code) {
                return s;
            }
        }
        throw new BizException(400, "非法的入库单状态: " + code);
    }

    /**
     * 判断当前状态能否跳转到 target。
     * <p>合法流转：
     * <pre>
     * DRAFT   -> PENDING   (提交)
     * PENDING -> APPROVED  (审核通过)
     * PENDING -> REJECTED  (审核驳回)
     * APPROVED-> DONE      (执行入库)
     * </pre>
     * 其余一律 false（拦截非法跳转）。
     */
    public boolean canTransitTo(StockInStatus target) {
        switch (this) {
            case DRAFT:
                // 草稿可提交
                return target == PENDING;
            case PENDING:
                // 待审核可"通过"或"驳回(回草稿)"
                return target == APPROVED || target == DRAFT;
            case APPROVED:
                // 已审核可"执行入库"
                return target == DONE;
            default:
                // DONE 是终态不可再跳转
                return false;
        }
    }
}
