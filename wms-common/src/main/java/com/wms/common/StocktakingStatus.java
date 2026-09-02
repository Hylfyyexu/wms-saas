package com.wms.common;

/**
 * 盘点单状态枚举（F13 流程）
 *
 * <p>盘点状态与出入库不同（只有 4 个状态，且无"驳回"）：
 * <pre>
 *   草稿(0) --发起盘点--> 盘点中(1) --录入实盘完成--> 待确认(2) --确认--> 已完成(3)
 * </pre>
 *
 * <p>流转：
 * <ul>
 *   <li>DRAFT(0)    草稿：刚创建，选了仓库，还没生成明细。</li>
 *   <li>IN_PROGRESS(1) 盘点中：已发起，锁定了账面数，正在录入实盘。</li>
 *   <li>PENDING_CONFIRM(2) 待确认：实盘全部录入完，diff 已算好，等人确认。</li>
 *   <li>DONE(3)     已完成：确认后按实盘修正库存 + 写差异流水，终态。</li>
 * </ul>
 */
public enum StocktakingStatus {

    DRAFT(0, "草稿"),
    IN_PROGRESS(1, "盘点中"),
    PENDING_CONFIRM(2, "待确认"),
    DONE(3, "已完成");

    private final int code;
    private final String desc;

    StocktakingStatus(int code, String desc) {
        this.code = code;
        this.desc = desc;
    }

    public int getCode() {
        return code;
    }

    public String getDesc() {
        return desc;
    }

    public static StocktakingStatus fromCode(int code) {
        for (StocktakingStatus s : values()) {
            if (s.code == code) {
                return s;
            }
        }
        throw new BizException(400, "非法的盘点单状态: " + code);
    }

    /**
     * 状态机合法流转校验。
     */
    public boolean canTransitTo(StocktakingStatus target) {
        switch (this) {
            case DRAFT:
                return target == IN_PROGRESS;          // 发起盘点
            case IN_PROGRESS:
                return target == PENDING_CONFIRM;      // 录入完成
            case PENDING_CONFIRM:
                return target == DONE;                 // 确认
            default:
                return false;                          // DONE 终态
        }
    }
}
