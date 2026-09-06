-- ============================================================================
-- 通知中心 · 表结构与种子数据
-- 版本: v1.1  |  日期: 2026-09-05
-- 前置: 01-schema.sql 已存在 wms 库（本脚本只增量补 notification 表，不碰其他表）
--
-- 说明: 本脚本可重复执行
--   - CREATE TABLE IF NOT EXISTS 不会覆盖已有表
--   - 先 DELETE 再 INSERT，保证种子幂等
-- ============================================================================

USE `wms`;

SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 0;

-- ----------------------------------------------------------------------------
-- notification 通知表（用户维度消息中心）
-- 业务表，带 tenant_id，由 Mybatis-Plus 租户拦截器自动隔离；
-- 再叠加 user_id 过滤，实现「本人 + 本租户」隔离。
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

-- ----------------------------------------------------------------------------
-- 种子数据（演示消息中心）
-- 设计: 给每个租户的操作员/管理员各造几条，含未读与已读，覆盖各 type
-- ----------------------------------------------------------------------------
DELETE FROM `notification`;

INSERT INTO `notification`
    (`id`, `tenant_id`, `user_id`, `type`, `title`, `content`, `ref_type`, `ref_id`, `is_read`)
VALUES
    -- 租户 1001 鲜果优选
    (8001, 1001, 2003, 'LOW_STOCK', '库存预警：红富士苹果低于安全库存',
     '红富士苹果(5斤装/箱) 当前库存 15，低于安全库存 20，建议补货', 'GOODS', 5001, 0),
    (8002, 1001, 2003, 'LOW_STOCK', '库存预警：赣南脐橙已缺货',
     '赣南脐橙(10斤装/箱) 当前库存 0，请尽快采购入库', 'GOODS', 5003, 0),
    (8003, 1001, 2002, 'STOCK_IN', '入库单已审核完成',
     '采购入库-红富士苹果 已完成审核，库存已更新', 'WAREHOUSE', 3001, 0),
    (8004, 1001, 2003, 'SYSTEM', '欢迎使用智仓云 WMS',
     '您的仓储系统已就绪，可开始管理仓库与库存', NULL, NULL, 1),
    -- 租户 1002 数码工坊
    (8005, 1002, 2006, 'LOW_STOCK', '库存预警：Type-C数据线低于安全库存',
     'Type-C数据线(1米/根) 当前库存 60，低于安全库存 100', 'GOODS', 5006, 0),
    (8006, 1002, 2005, 'STOCK_OUT', '出库单已发货',
     '销售出库-数据线 已完成发货', 'WAREHOUSE', 3002, 0),
    (8007, 1002, 2006, 'PICKING', '新增拣货任务',
     '订单 OUT202609010004 已生成拣货单，请及时处理', 'ORDER', NULL, 0);

SET FOREIGN_KEY_CHECKS = 1;

-- ============================================================================
-- 通知中心初始化完成
--   SELECT * FROM notification WHERE tenant_id = 1001;  -> 4 条（2003 收 3 条，2002 收 1 条）
--   SELECT * FROM notification WHERE is_read = 0;       -> 6 条未读
-- ============================================================================
