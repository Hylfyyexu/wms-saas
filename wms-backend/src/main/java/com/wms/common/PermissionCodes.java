package com.wms.common;

/**
 * 套餐权限功能码常量（D-003）
 *
 * <p>套餐权限是一组「功能码」的有序集合，存储在 tenant_package.permission_json。
 * 字段约定：{@code ["BASIC","STOCKTAKING","AI_AGENT","MULTI_WAREHOUSE"]}。
 *
 * <p><b>为什么用常量而不是枚举？</b><br>
 * 权限码会以字符串形式出现在数据库 JSON 字段里、@RequirePackage 注解里、AOP 校验里。
 * 用字符串常量保证"编译期可查、运行时可直接比对"，避免枚举反序列化问题。
 *
 * <p><b>权限码语义（与 seed 数据一致）：</b>
 * <ul>
 *   <li>{@link #BASIC} 基础出入库 —— 所有套餐都有</li>
 *   <li>{@link #STOCKTAKING} 库存盘点 —— 仅高级版</li>
 *   <li>{@link #AI_AGENT} AI 智能助手 —— 仅高级版（M5/STEP-11 使用）</li>
 *   <li>{@link #MULTI_WAREHOUSE} 多仓库管理 —— 仅高级版（二期）</li>
 * </ul>
 *
 * <p><b>新增权限码的步骤：</b>
 * <ol>
 *   <li>在这里加一个常量</li>
 *   <li>在 seed 数据相应套餐的 permission_json 里追加</li>
 *   <li>在需要限制的 Controller 上加 {@code @RequirePackage(PermissionCodes.XXX)}</li>
 * </ol>
 */
public final class PermissionCodes {

    /** 基础出入库（所有套餐默认包含） */
    public static final String BASIC = "BASIC";

    /** 库存盘点（仅高级版开放） */
    public static final String STOCKTAKING = "STOCKTAKING";

    /** AI 智能助手（仅高级版，M5/STEP-11 启用） */
    public static final String AI_AGENT = "AI_AGENT";

    /** 多仓库管理（仅高级版，二期） */
    public static final String MULTI_WAREHOUSE = "MULTI_WAREHOUSE";

    private PermissionCodes() {
        // 工具类，禁止实例化
    }
}