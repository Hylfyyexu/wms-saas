package com.wms.common;

/**
 * 电商订单状态枚举（D-002 链路）
 *
 * <pre>
 *   待拣货(0) --生成拣货单--> 拣货中(1) --拣货完成--> 已拣货(2) --出库审核/执行--> 已发货(3)
 *                                                                   (中途可)--> 已取消(4)
 * </pre>
 */
public enum OrderStatus {

    WAIT_PICK(0, "待拣货"),
    PICKING(1, "拣货中"),
    PICKED(2, "已拣货"),
    SHIPPED(3, "已发货"),
    CANCELLED(4, "已取消");

    private final int code;
    private final String desc;

    OrderStatus(int code, String desc) {
        this.code = code;
        this.desc = desc;
    }

    public int getCode() {
        return code;
    }

    public String getDesc() {
        return desc;
    }

    public static OrderStatus fromCode(int code) {
        for (OrderStatus s : values()) {
            if (s.code == code) {
                return s;
            }
        }
        throw new BizException(400, "非法的订单状态: " + code);
    }
}
