package com.wms.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 租户套餐实体，对应 tenant_package 表（平台级）
 *
 * <p>套餐是平台统一定义的（不归属任何租户），所以本表不带 tenant_id。
 * 每个租户通过 {@link Tenant#getPackageId()} 关联到本表，决定该租户能用什么功能。
 *
 * <p><b>关键字段：</b>
 * <ul>
 *   <li>{@link #code} —— 套餐编码（BASIC / PREMIUM），全表唯一，业务层用这个做匹配</li>
 *   <li>{@link #permissionJson} —— 权限码 JSON 数组字符串，格式：
 *       {@code ["BASIC","STOCKTAKING","AI_AGENT","MULTI_WAREHOUSE"]}
 *       —— 这是 D-003 切面的核心数据源</li>
 *   <li>{@link #status} —— 1 启用 / 0 停用。停用的套餐不允许新租户订阅</li>
 * </ul>
 *
 * <p><b>permissionJson 为何不拆成关联表？</b><br>
 * 权限码数量少且固定（4 个），且只有"包含/不包含"关系，用 JSON 数组最简单。
 * 如果未来权限码变成"按数量配额"（如"最多 5 个仓库"），才考虑拆表。
 */
@Data
@TableName("tenant_package")
public class TenantPackage {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 套餐名称：基础版 / 高级版 */
    private String packageName;

    /** 套餐编码：BASIC / PREMIUM，业务层匹配用 */
    private String code;

    /**
     * 权限码 JSON 数组字符串，如 {@code ["BASIC","STOCKTAKING","AI_AGENT","MULTI_WAREHOUSE"]}
     */
    private String permissionJson;

    /** 状态：1启用 0停用 */
    private Integer status;

    @TableLogic
    private Integer isDeleted;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;
}