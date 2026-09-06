-- ============================================================================
-- 电商仓储 SaaS-WMS · 数据库建表脚本
-- 版本: v1.0  |  日期: 2026-09-01  |  对应 STEP-02
-- 数据库: MySQL 9.4  |  字符集: utf8mb4
--
-- 表数量: 共 21 张
--   平台表 4 张 (sys_role / sys_user / tenant / tenant_package) —— 不带 tenant_id
--   业务表 17 张 —— 全部带 tenant_id（含 notification 通知表）
--
-- 设计要点:
--   1. 不用物理外键。用逻辑外键 + 注释标明关系。
--      原因: 物理外键会导致批量插入/删除性能骤降，且阻碍未来分库分表。
--      这是互联网公司通用做法，面试可讲。
--   2. 每张业务表都有 tenant_id，且索引必须以 tenant_id 打头。
--      原因: 所有查询都会被 Mybatis-Plus 拦截器自动拼 WHERE tenant_id = ?，
--      索引不以 tenant_id 打头会导致索引失效，全表扫描。
--   3. 唯一约束全部是「租户内唯一」而非「全局唯一」。
--      例: (tenant_id, sku_code) 而不是 (sku_code)
--      原因: 不同租户的商家完全可能用同一个 SKU 编码。
--   4. 主键统一 BIGINT，由雪花算法生成，不用自增。
--      原因: 自增 ID 在分库分表时会冲突，且会暴露业务量。
-- ============================================================================

SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 0;

CREATE DATABASE IF NOT EXISTS `wms`
    DEFAULT CHARACTER SET utf8mb4
    COLLATE utf8mb4_unicode_ci;

USE `wms`;


-- ============================================================================
-- 一、平台表（不带 tenant_id，被 Mybatis-Plus 租户拦截器设为白名单）
-- ============================================================================

-- ----------------------------------------------------------------------------
-- 1. sys_role 角色表
-- ----------------------------------------------------------------------------
DROP TABLE IF EXISTS `sys_role`;
CREATE TABLE `sys_role` (
    `id`          BIGINT       NOT NULL COMMENT '主键，雪花ID',
    `role_code`   VARCHAR(32)  NOT NULL COMMENT '角色编码: PLATFORM=平台管理员 / TENANT_ADMIN=租户管理员 / OPERATOR=仓库操作员',
    `role_name`   VARCHAR(64)  NOT NULL COMMENT '角色名称',
    `description` VARCHAR(255)          COMMENT '角色描述',
    `is_deleted`  TINYINT      NOT NULL DEFAULT 0 COMMENT '逻辑删除: 0未删 1已删',
    `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_role_code` (`role_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='角色表（平台级，无租户概念）';


-- ----------------------------------------------------------------------------
-- 2. tenant 租户表（商家）
-- ----------------------------------------------------------------------------
DROP TABLE IF EXISTS `tenant`;
CREATE TABLE `tenant` (
    `id`          BIGINT       NOT NULL COMMENT '主键，雪花ID',
    `tenant_name` VARCHAR(128) NOT NULL COMMENT '租户名称（商家名称）',
    `contact`     VARCHAR(64)           COMMENT '联系人',
    `phone`       VARCHAR(32)           COMMENT '联系电话',
    `package_id`  BIGINT                COMMENT '套餐ID，逻辑外键 -> tenant_package.id',
    `expire_time` DATETIME              COMMENT '套餐到期时间，定时任务扫描此字段（D-005）',
    `status`      TINYINT      NOT NULL DEFAULT 1 COMMENT '状态: 1启用 0停用。停用后该租户所有账号无法登录',
    `is_deleted`  TINYINT      NOT NULL DEFAULT 0 COMMENT '逻辑删除，租户只软删，避免破坏历史单据',
    `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_tenant_name` (`tenant_name`),
    KEY `idx_expire_time` (`expire_time`) COMMENT '定时任务扫描用',
    KEY `idx_package_id` (`package_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='租户表（商家），平台级';


-- ----------------------------------------------------------------------------
-- 3. sys_user 用户表
-- 【重点】D-004 决策：本表被设为租户拦截器白名单，Mybatis-Plus 不会自动拼 tenant_id
--      因此租户管理员查询本租户账号时，Service 层必须手动拼 tenant_id = ?
--      这是全项目最容易出越权漏洞的位置
-- ----------------------------------------------------------------------------
DROP TABLE IF EXISTS `sys_user`;
CREATE TABLE `sys_user` (
    `id`         BIGINT       NOT NULL COMMENT '主键，雪花ID',
    `username`   VARCHAR(64)  NOT NULL COMMENT '登录用户名，全局唯一',
    `password`   VARCHAR(128) NOT NULL COMMENT 'BCrypt加密后的密码，绝不存明文',
    `nickname`   VARCHAR(64)           COMMENT '昵称/真实姓名',
    `role_id`    BIGINT       NOT NULL COMMENT '角色ID，逻辑外键 -> sys_role.id',
    `tenant_id`  BIGINT                COMMENT '租户ID。平台管理员为NULL，租户用户必填',
    `status`     TINYINT      NOT NULL DEFAULT 1 COMMENT '状态: 1启用 0停用',
    `is_deleted` TINYINT      NOT NULL DEFAULT 0,
    `create_time` DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time` DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_username` (`username`),
    KEY `idx_tenant_id` (`tenant_id`) COMMENT '手动拼租户条件时走这个索引',
    KEY `idx_role_id` (`role_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户表。注意: 平台管理员的 tenant_id 为 NULL';


-- ----------------------------------------------------------------------------
-- 4. tenant_package 租户套餐表
-- 【说明】原设计文档把此表列在业务表区，但套餐是平台统一定义的，
--        不应属于任何租户，故归为平台表，不带 tenant_id。
-- ----------------------------------------------------------------------------
DROP TABLE IF EXISTS `tenant_package`;
CREATE TABLE `tenant_package` (
    `id`              BIGINT      NOT NULL COMMENT '主键，雪花ID',
    `package_name`    VARCHAR(64) NOT NULL COMMENT '套餐名称: 基础版 / 高级版',
    `code`            VARCHAR(32) NOT NULL COMMENT '套餐编码: BASIC / PREMIUM',
    `permission_json` TEXT                 COMMENT '权限码JSON数组，如 ["BASIC","STOCKTAKING","AI_AGENT","MULTI_WAREHOUSE"]（D-003）',
    `status`          TINYINT     NOT NULL DEFAULT 1 COMMENT '状态: 1启用 0停用',
    `is_deleted`      TINYINT     NOT NULL DEFAULT 0,
    `create_time`     DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time`     DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_code` (`code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='租户套餐表（平台级），控制功能开关';


-- ============================================================================
-- 二、基础资料（均带 tenant_id）
-- ============================================================================

-- ----------------------------------------------------------------------------
-- 5. warehouse 仓库表
-- ----------------------------------------------------------------------------
DROP TABLE IF EXISTS `warehouse`;
CREATE TABLE `warehouse` (
    `id`             BIGINT       NOT NULL COMMENT '主键，雪花ID',
    `tenant_id`      BIGINT       NOT NULL COMMENT '租户ID',
    `warehouse_code` VARCHAR(64)  NOT NULL COMMENT '仓库编码，租户内唯一',
    `name`           VARCHAR(128) NOT NULL COMMENT '仓库名称',
    `type`           TINYINT      NOT NULL DEFAULT 1 COMMENT '类型: 1中心仓 2前置仓',
    `address`        VARCHAR(255)          COMMENT '仓库地址',
    `status`         TINYINT      NOT NULL DEFAULT 1 COMMENT '状态: 1启用 0停用',
    `is_deleted`     TINYINT      NOT NULL DEFAULT 0,
    `create_time`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_tenant_code` (`tenant_id`, `warehouse_code`) COMMENT '租户内编码唯一，不同租户可重名',
    KEY `idx_tenant_id` (`tenant_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='仓库表';


-- ----------------------------------------------------------------------------
-- 6. location 库位表
-- ----------------------------------------------------------------------------
DROP TABLE IF EXISTS `location`;
CREATE TABLE `location` (
    `id`            BIGINT      NOT NULL COMMENT '主键，雪花ID',
    `tenant_id`     BIGINT      NOT NULL COMMENT '租户ID',
    `warehouse_id`  BIGINT      NOT NULL COMMENT '所属仓库ID，逻辑外键 -> warehouse.id',
    `location_code` VARCHAR(64) NOT NULL COMMENT '库位编码，仓库内唯一',
    `type`          TINYINT     NOT NULL DEFAULT 2 COMMENT '类型: 1收货区 2存储区 3拣货区 4发货区',
    `status`        TINYINT     NOT NULL DEFAULT 1 COMMENT '状态: 1启用 0停用',
    `coor_x`        INT         NOT NULL DEFAULT 0 COMMENT '拣货坐标 X（栅格列），波次拣货路径规划用（二期 STEP-15）',
    `coor_y`        INT         NOT NULL DEFAULT 0 COMMENT '拣货坐标 Y（栅格行），波次拣货路径规划用（二期 STEP-15）',
    `is_deleted`    TINYINT     NOT NULL DEFAULT 0,
    `create_time`   DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time`   DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_wh_code` (`warehouse_id`, `location_code`) COMMENT '仓库内编码唯一',
    KEY `idx_tenant_id` (`tenant_id`),
    KEY `idx_warehouse_id` (`warehouse_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='库位表，挂靠在仓库下';


-- ----------------------------------------------------------------------------
-- 7. goods 商品SKU表
-- ----------------------------------------------------------------------------
DROP TABLE IF EXISTS `goods`;
CREATE TABLE `goods` (
    `id`           BIGINT       NOT NULL COMMENT '主键，雪花ID',
    `tenant_id`    BIGINT       NOT NULL COMMENT '租户ID',
    `sku_code`     VARCHAR(64)  NOT NULL COMMENT 'SKU编码，租户内唯一',
    `name`         VARCHAR(128) NOT NULL COMMENT '商品名称',
    `barcode`      VARCHAR(64)           COMMENT '条形码',
    `spec`         VARCHAR(128)          COMMENT '规格型号',
    `unit`         VARCHAR(16)  NOT NULL DEFAULT '件' COMMENT '计量单位',
    `image`        VARCHAR(255)          COMMENT '商品图片URL',
    `safety_stock` INT          NOT NULL DEFAULT 0 COMMENT '【核心】安全库存阈值，AI-Agent 补货判断依据',
    `status`       TINYINT      NOT NULL DEFAULT 1 COMMENT '状态: 1上架 0下架',
    `is_deleted`   TINYINT      NOT NULL DEFAULT 0,
    `create_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_tenant_sku` (`tenant_id`, `sku_code`) COMMENT '租户内SKU编码唯一',
    KEY `idx_tenant_id` (`tenant_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='商品SKU表。safety_stock 是 Agent 补货判断的关键字段';


-- ============================================================================
-- 三、库存（核心）
-- ============================================================================

-- ----------------------------------------------------------------------------
-- 8. inventory 实时库存表
-- 【核心设计】唯一索引必须包含 tenant_id:
--   uk_inv (tenant_id, warehouse_id, location_id, goods_id)
--   原设计文档写的是 (warehouse+location+goods)，漏了 tenant_id。
--   在共享库多租户模型下这是致命的: 两个租户在同一库位存同一商品会主键冲突。
-- ----------------------------------------------------------------------------
DROP TABLE IF EXISTS `inventory`;
CREATE TABLE `inventory` (
    `id`              BIGINT  NOT NULL COMMENT '主键，雪花ID',
    `tenant_id`       BIGINT  NOT NULL COMMENT '租户ID',
    `warehouse_id`    BIGINT  NOT NULL COMMENT '仓库ID',
    `location_id`     BIGINT  NOT NULL COMMENT '库位ID',
    `goods_id`        BIGINT  NOT NULL COMMENT '商品ID',
    `quantity`        INT     NOT NULL DEFAULT 0 COMMENT '在库数量',
    `frozen_quantity` INT     NOT NULL DEFAULT 0 COMMENT '冻结数量（拣货占用，D-001: 拣货只改这个字段）',
    `version`         INT     NOT NULL DEFAULT 0 COMMENT '乐观锁版本号，防并发超卖',
    `is_deleted`      TINYINT NOT NULL DEFAULT 0,
    `create_time`     DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time`     DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_inv` (`tenant_id`, `warehouse_id`, `location_id`, `goods_id`) COMMENT '同一租户+仓库+库位+商品 唯一',
    KEY `idx_tenant_id` (`tenant_id`),
    KEY `idx_goods_id` (`goods_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='实时库存表。可用量 = quantity - frozen_quantity';


-- ----------------------------------------------------------------------------
-- 9. inventory_log 库存流水表
-- 【核心设计】库存主档只存当前量，所有变动留痕到这张表，用于对账与追溯。
--   change_type 覆盖 D-001 决策的冻结/解冻场景。
-- ----------------------------------------------------------------------------
DROP TABLE IF EXISTS `inventory_log`;
CREATE TABLE `inventory_log` (
    `id`           BIGINT      NOT NULL COMMENT '主键，雪花ID',
    `tenant_id`    BIGINT      NOT NULL COMMENT '租户ID',
    `warehouse_id` BIGINT      NOT NULL COMMENT '仓库ID',
    `location_id`  BIGINT               COMMENT '库位ID',
    `goods_id`     BIGINT      NOT NULL COMMENT '商品ID',
    `change_type`  VARCHAR(16) NOT NULL COMMENT '变动类型: IN入库 / OUT出库 / ADJUST盘点调整 / FREEZE冻结 / UNFREEZE解冻',
    `change_qty`   INT         NOT NULL COMMENT '变动数量，正数增加负数减少',
    `before_qty`   INT         NOT NULL COMMENT '变动前数量',
    `after_qty`    INT         NOT NULL COMMENT '变动后数量',
    `ref_no`       VARCHAR(64)          COMMENT '关联业务单号（入库单号/出库单号/盘点单号）',
    `operator_id`  BIGINT               COMMENT '操作人ID',
    `remark`       VARCHAR(255)         COMMENT '备注',
    `create_time`  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_tenant_id` (`tenant_id`),
    KEY `idx_goods_id` (`goods_id`),
    KEY `idx_ref_no` (`ref_no`) COMMENT '按单号追溯流水',
    KEY `idx_create_time` (`create_time`) COMMENT 'Agent 滞销分析按时间范围查（D-014）',
    KEY `idx_tenant_goods_time` (`tenant_id`, `goods_id`, `create_time`) COMMENT 'Agent 查询最近N天某SKU流水的复合索引'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='库存流水表，所有库存变动必须留痕';


-- ============================================================================
-- 四、单据流程
-- ============================================================================

-- ----------------------------------------------------------------------------
-- 10. stock_in 入库单主表
-- 状态机: 0草稿 -> 1待审核 -> 2已审核 -> 3已完成
--                        \-> 4已驳回 -> 回到0草稿
-- ----------------------------------------------------------------------------
DROP TABLE IF EXISTS `stock_in`;
CREATE TABLE `stock_in` (
    `id`           BIGINT       NOT NULL COMMENT '主键，雪花ID',
    `tenant_id`    BIGINT       NOT NULL COMMENT '租户ID',
    `in_no`        VARCHAR(64)  NOT NULL COMMENT '入库单号: IN + yyyyMMdd + 4位序号',
    `warehouse_id` BIGINT       NOT NULL COMMENT '入库仓库ID',
    `source`       VARCHAR(16)  NOT NULL COMMENT '来源: PURCHASE采购 / RETURN退货 / TRANSFER调拨 / OTHER其他（D-011）',
    `status`       TINYINT      NOT NULL DEFAULT 0 COMMENT '0草稿 1待审核 2已审核 3已完成 4已驳回',
    `operator_id`  BIGINT                COMMENT '创建人ID',
    `auditor_id`   BIGINT                COMMENT '审核人ID',
    `audit_time`   DATETIME              COMMENT '审核时间',
    `remark`       VARCHAR(255)          COMMENT '备注。source=OTHER时必填',
    `is_deleted`   TINYINT      NOT NULL DEFAULT 0,
    `create_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_in_no` (`in_no`),
    KEY `idx_tenant_id` (`tenant_id`),
    KEY `idx_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='入库单主表';


-- ----------------------------------------------------------------------------
-- 11. stock_in_item 入库单明细表
-- ----------------------------------------------------------------------------
DROP TABLE IF EXISTS `stock_in_item`;
CREATE TABLE `stock_in_item` (
    `id`          BIGINT      NOT NULL COMMENT '主键，雪花ID',
    `tenant_id`   BIGINT      NOT NULL COMMENT '租户ID',
    `stock_in_id` BIGINT      NOT NULL COMMENT '入库单ID，逻辑外键 -> stock_in.id',
    `goods_id`    BIGINT      NOT NULL COMMENT '商品ID',
    `quantity`    INT         NOT NULL COMMENT '入库数量',
    `remark`      VARCHAR(255)          COMMENT '备注',
    `is_deleted`  TINYINT     NOT NULL DEFAULT 0,
    `create_time` DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_stock_in_id` (`stock_in_id`),
    KEY `idx_tenant_id` (`tenant_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='入库单明细表';


-- ----------------------------------------------------------------------------
-- 12. stock_out 出库单主表
-- 【重点】D-001 决策: 全项目唯一扣减 inventory.quantity 的地方，
--        就是这张单的 status 变为 3已完成 的那一刻。
-- ----------------------------------------------------------------------------
DROP TABLE IF EXISTS `stock_out`;
CREATE TABLE `stock_out` (
    `id`           BIGINT       NOT NULL COMMENT '主键，雪花ID',
    `tenant_id`    BIGINT       NOT NULL COMMENT '租户ID',
    `out_no`       VARCHAR(64)  NOT NULL COMMENT '出库单号: OUT + yyyyMMdd + 4位序号',
    `warehouse_id` BIGINT       NOT NULL COMMENT '出库仓库ID',
    `type`         VARCHAR(16)  NOT NULL COMMENT '类型: SALES销售 / PICK领用 / DAMAGE报损 / TRANSFER调拨（D-012）',
    `status`       TINYINT      NOT NULL DEFAULT 0 COMMENT '0草稿 1待审核 2已审核 3已完成 4已驳回',
    `operator_id`  BIGINT                COMMENT '创建人ID',
    `auditor_id`   BIGINT                COMMENT '审核人ID',
    `audit_time`   DATETIME              COMMENT '审核时间',
    `remark`       VARCHAR(255)          COMMENT '备注',
    `is_deleted`   TINYINT      NOT NULL DEFAULT 0,
    `create_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_out_no` (`out_no`),
    KEY `idx_tenant_id` (`tenant_id`),
    KEY `idx_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='出库单主表。库存扣减的唯一入口（D-001）';


-- ----------------------------------------------------------------------------
-- 13. stock_out_item 出库单明细表
-- ----------------------------------------------------------------------------
DROP TABLE IF EXISTS `stock_out_item`;
CREATE TABLE `stock_out_item` (
    `id`           BIGINT      NOT NULL COMMENT '主键，雪花ID',
    `tenant_id`    BIGINT      NOT NULL COMMENT '租户ID',
    `stock_out_id` BIGINT      NOT NULL COMMENT '出库单ID，逻辑外键 -> stock_out.id',
    `goods_id`     BIGINT      NOT NULL COMMENT '商品ID',
    `quantity`     INT         NOT NULL COMMENT '出库数量',
    `remark`       VARCHAR(255)          COMMENT '备注',
    `is_deleted`   TINYINT     NOT NULL DEFAULT 0,
    `create_time`  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_stock_out_id` (`stock_out_id`),
    KEY `idx_tenant_id` (`tenant_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='出库单明细表';


-- ----------------------------------------------------------------------------
-- 14. stocktaking 盘点单主表
-- 状态: 0草稿(已锁定账面数) 1盘点中 2待确认 3已完成
-- 【待确认】盘点期间是否锁定库存禁止出入库，见决策记录"待补充"
-- ----------------------------------------------------------------------------
DROP TABLE IF EXISTS `stocktaking`;
CREATE TABLE `stocktaking` (
    `id`           BIGINT       NOT NULL COMMENT '主键，雪花ID',
    `tenant_id`    BIGINT       NOT NULL COMMENT '租户ID',
    `take_no`      VARCHAR(64)  NOT NULL COMMENT '盘点单号: TK + yyyyMMdd + 4位序号',
    `warehouse_id` BIGINT       NOT NULL COMMENT '盘点仓库ID',
    `status`       TINYINT      NOT NULL DEFAULT 0 COMMENT '0草稿 1盘点中 2待确认 3已完成',
    `operator_id`  BIGINT                COMMENT '发起人ID',
    `confirm_time` DATETIME              COMMENT '确认时间',
    `remark`       VARCHAR(255)          COMMENT '备注',
    `is_deleted`   TINYINT      NOT NULL DEFAULT 0,
    `create_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_take_no` (`take_no`),
    KEY `idx_tenant_id` (`tenant_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='盘点单主表';


-- ----------------------------------------------------------------------------
-- 15. stocktaking_item 盘点明细表
-- 差异计算: diff_qty = real_qty - book_qty （正数为盘盈，负数为盘亏）
-- ----------------------------------------------------------------------------
DROP TABLE IF EXISTS `stocktaking_item`;
CREATE TABLE `stocktaking_item` (
    `id`             BIGINT      NOT NULL COMMENT '主键，雪花ID',
    `tenant_id`      BIGINT      NOT NULL COMMENT '租户ID',
    `stocktaking_id` BIGINT      NOT NULL COMMENT '盘点单ID，逻辑外键 -> stocktaking.id',
    `goods_id`       BIGINT      NOT NULL COMMENT '商品ID',
    `location_id`    BIGINT               COMMENT '库位ID',
    `book_qty`       INT         NOT NULL DEFAULT 0 COMMENT '账面数量（发起盘点时锁定）',
    `real_qty`       INT                  COMMENT '实盘数量',
    `diff_qty`       INT                  COMMENT '差异数量 = 实盘 - 账面',
    `is_deleted`     TINYINT     NOT NULL DEFAULT 0,
    `create_time`    DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_stocktaking_id` (`stocktaking_id`),
    KEY `idx_tenant_id` (`tenant_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='盘点明细表';


-- ============================================================================
-- 五、电商订单与拣货
-- ============================================================================

-- ----------------------------------------------------------------------------
-- 16. wms_order 电商订单表
-- 一期数据来源: 手动录入 / Excel 导入，不接平台 API
-- ----------------------------------------------------------------------------
DROP TABLE IF EXISTS `wms_order`;
CREATE TABLE `wms_order` (
    `id`           BIGINT       NOT NULL COMMENT '主键，雪花ID',
    `tenant_id`    BIGINT       NOT NULL COMMENT '租户ID',
    `order_no`     VARCHAR(64)  NOT NULL COMMENT '订单号，全局唯一（不同平台订单号不会重复）',
    `platform`     VARCHAR(16)  NOT NULL COMMENT '平台: TAOBAO淘宝 / JD京东 / PDD拼多多 / DOUYIN抖音 / OTHER其他（D-009）',
    `buyer_name`   VARCHAR(64)           COMMENT '买家姓名',
    `buyer_phone`  VARCHAR(32)           COMMENT '买家电话',
    `address`      VARCHAR(255)          COMMENT '收货地址',
    `warehouse_id` BIGINT                COMMENT '发货仓库ID',
    `status`       TINYINT      NOT NULL DEFAULT 0 COMMENT '0待拣货 1拣货中 2已拣货 3已发货 4已取消',
    `remark`       VARCHAR(255)          COMMENT '备注',
    `is_deleted`   TINYINT      NOT NULL DEFAULT 0,
    `create_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_order_no` (`order_no`) COMMENT '订单号全局唯一，防止重复导入',
    KEY `idx_tenant_id` (`tenant_id`),
    KEY `idx_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='电商订单表';


-- ----------------------------------------------------------------------------
-- 17. wms_order_item 订单明细表
-- ----------------------------------------------------------------------------
DROP TABLE IF EXISTS `wms_order_item`;
CREATE TABLE `wms_order_item` (
    `id`        BIGINT      NOT NULL COMMENT '主键，雪花ID',
    `tenant_id` BIGINT      NOT NULL COMMENT '租户ID',
    `order_id`  BIGINT      NOT NULL COMMENT '订单ID，逻辑外键 -> wms_order.id',
    `goods_id`  BIGINT      NOT NULL COMMENT '商品ID',
    `quantity`  INT         NOT NULL COMMENT '购买数量',
    `is_deleted` TINYINT    NOT NULL DEFAULT 0,
    `create_time` DATETIME  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_order_id` (`order_id`),
    KEY `idx_tenant_id` (`tenant_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='电商订单明细表';


-- ----------------------------------------------------------------------------
-- 18. picking 拣货单表
-- 【D-010 决策】一期采用方案A: 一个订单对应一张拣货单（1:1）
--   batch_no 字段一期恒为 NULL，二期做波次聚合时启用，不改表结构
-- ----------------------------------------------------------------------------
DROP TABLE IF EXISTS `picking`;
CREATE TABLE `picking` (
    `id`           BIGINT       NOT NULL COMMENT '主键，雪花ID',
    `tenant_id`    BIGINT       NOT NULL COMMENT '租户ID',
    `pick_no`      VARCHAR(64)  NOT NULL COMMENT '拣货单号: PK + yyyyMMdd + 4位序号',
    `warehouse_id` BIGINT       NOT NULL COMMENT '拣货仓库ID',
    `batch_no`     VARCHAR(64)           COMMENT '波次号，一期恒NULL，二期波次聚合用（D-010）',
    `status`       TINYINT      NOT NULL DEFAULT 0 COMMENT '0待拣货 1拣货中 2已完成 3已取消',
    `operator_id`  BIGINT                COMMENT '拣货人ID',
    `finish_time`  DATETIME              COMMENT '完成时间，此时触发自动生成出库单（D-002）',
    `remark`       VARCHAR(255)          COMMENT '备注',
    `is_deleted`   TINYINT      NOT NULL DEFAULT 0,
    `create_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_pick_no` (`pick_no`),
    KEY `idx_tenant_id` (`tenant_id`),
    KEY `idx_batch_no` (`batch_no`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='拣货单表。只操作 frozen_quantity，不碰 quantity（D-001）';


-- ----------------------------------------------------------------------------
-- 19. picking_item 拣货明细表
-- ----------------------------------------------------------------------------
DROP TABLE IF EXISTS `picking_item`;
CREATE TABLE `picking_item` (
    `id`         BIGINT      NOT NULL COMMENT '主键，雪花ID',
    `tenant_id`  BIGINT      NOT NULL COMMENT '租户ID',
    `picking_id` BIGINT      NOT NULL COMMENT '拣货单ID，逻辑外键 -> picking.id',
    `order_id`   BIGINT      NOT NULL COMMENT '关联订单ID（D-010方案A: 一一对应）',
    `goods_id`   BIGINT      NOT NULL COMMENT '商品ID',
    `location_id` BIGINT              COMMENT '拣货库位ID',
    `quantity`   INT         NOT NULL COMMENT '应拣数量',
    `picked_qty` INT         NOT NULL DEFAULT 0 COMMENT '已拣数量',
    `is_deleted` TINYINT     NOT NULL DEFAULT 0,
    `create_time` DATETIME   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_picking_id` (`picking_id`),
    KEY `idx_order_id` (`order_id`),
    KEY `idx_tenant_id` (`tenant_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='拣货明细表';


-- ============================================================================
-- 六、AI-Agent
-- ============================================================================

-- ----------------------------------------------------------------------------
-- 20. agent_chat_record Agent会话记录表
-- 说明: Redis 存「最近20条」热数据供上下文拼装（key: agent:session:{sessionId}）
--       本表存全量落库，用于审计、复盘、以及 Redis 过期后的历史回看
-- ----------------------------------------------------------------------------
DROP TABLE IF EXISTS `agent_chat_record`;
CREATE TABLE `agent_chat_record` (
    `id`         BIGINT      NOT NULL COMMENT '主键，雪花ID',
    `tenant_id`  BIGINT      NOT NULL COMMENT '租户ID',
    `user_id`    BIGINT      NOT NULL COMMENT '用户ID',
    `session_id` VARCHAR(64) NOT NULL COMMENT '会话ID，与Redis key 一致',
    `role`       VARCHAR(16) NOT NULL COMMENT '角色: user / assistant / tool',
    `content`    TEXT                 COMMENT '消息内容',
    `create_time` DATETIME   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_session_id` (`session_id`) COMMENT '按会话查历史',
    KEY `idx_tenant_id` (`tenant_id`),
    KEY `idx_tenant_session` (`tenant_id`, `session_id`, `create_time`) COMMENT '租户隔离下的会话历史查询'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Agent会话记录表，Redis存热数据，本表存全量';


-- ----------------------------------------------------------------------------
-- 21. notification 通知表
-- 说明: 用户维度的消息中心。tenant_id 走租户隔离，user_id 定位收件人。
--       同一个租户内不同账号看到各自的通知（如仓库管理员看到入库完成提醒）。
-- ----------------------------------------------------------------------------
DROP TABLE IF EXISTS `notification`;
CREATE TABLE `notification` (
    `id`         BIGINT      NOT NULL COMMENT '主键，雪花ID',
    `tenant_id`  BIGINT      NOT NULL COMMENT '租户ID',
    `user_id`    BIGINT      NOT NULL COMMENT '收件人用户ID，逻辑外键 -> sys_user.id',
    `type`       VARCHAR(32) NOT NULL DEFAULT 'SYSTEM' COMMENT '类型: SYSTEM系统 / STOCK_IN入库 / STOCK_OUT出库 / LOW_STOCK库存预警 / PICKING拣货',
    `title`      VARCHAR(128) NOT NULL COMMENT '通知标题',
    `content`    VARCHAR(512)          COMMENT '通知正文',
    `ref_type`   VARCHAR(32)           COMMENT '关联业务类型: WAREHOUSE/GOODS/INVENTORY/ORDER 等，点击跳转用',
    `ref_id`     BIGINT                COMMENT '关联业务ID',
    `is_read`    TINYINT     NOT NULL DEFAULT 0 COMMENT '是否已读: 0未读 1已读',
    `is_deleted` TINYINT     NOT NULL DEFAULT 0 COMMENT '逻辑删除',
    `create_time` DATETIME   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time` DATETIME   NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_tenant_user_read` (`tenant_id`, `user_id`, `is_read`) COMMENT '消息中心列表/未读计数复合索引',
    KEY `idx_tenant_id` (`tenant_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='通知表，用户维度消息中心';


SET FOREIGN_KEY_CHECKS = 1;

-- ============================================================================
-- 建表完成。共 21 张表。
-- 下一步: 执行 02-seed.sql 灌入种子数据
-- ============================================================================
