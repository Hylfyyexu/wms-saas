package com.wms.common;

/**
 * 角色编码常量（与 sys_role.role_code 及 seed 数据一致）
 *
 * <p>角色 id 在 seed 里固定为 1/2/3，但代码里<b>不要依赖 id</b>（数据库可以重导、id 可变），
 * 一律用 role_code 做匹配。需要角色 id 时按 code 查 sys_role 表。
 */
public final class RoleCodes {

    /** 平台管理员：管理所有租户、套餐、全局配置，无租户归属（tenant_id = null） */
    public static final String PLATFORM = "PLATFORM";

    /** 租户管理员：管理本租户的账号、仓库、SKU、单据审核 */
    public static final String TENANT_ADMIN = "TENANT_ADMIN";

    /** 仓库操作员：执行入库、出库、盘点、拣货等具体操作 */
    public static final String OPERATOR = "OPERATOR";

    private RoleCodes() {
    }
}
