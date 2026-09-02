package com.wms.common;

/**
 * 拣货单状态枚举（D-010 方案A）
 *
 * <pre>
 *   待拣货(0) --开始拣货--> 拣货中(1) --拣货完成--> 已完成(2)
 *                                          (可取消)--> 已取消(3)
 * </pre>
 */
public enum PickingStatus {

    WAIT(0, "待拣货"),
    PICKING(1, "拣货中"),
    DONE(2, "已完成"),
    CANCELLED(3, "已取消");

    private final int code;
    private final String desc;

    PickingStatus(int code, String desc) {
        this.code = code;
        this.desc = desc;
    }

    public int getCode() {
        return code;
    }

    public String getDesc() {
        return desc;
    }

    public static PickingStatus fromCode(int code) {
        for (PickingStatus s : values()) {
            if (s.code == code) {
                return s;
            }
        }
        throw new BizException(400, "非法的拣货单状态: " + code);
    }

    /**
     * 状态机合法流转校验。
     */
    public boolean canTransitTo(PickingStatus target) {
        switch (this) {
            case WAIT:
                return target == PICKING;      // 开始拣货
            case PICKING:
                return target == DONE || target == CANCELLED; // 完成或取消
            default:
                return false;                  // DONE/CANCELLED 终态
        }
    }
}
