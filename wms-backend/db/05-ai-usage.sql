-- ============================================================
-- W2 · AI 用量统计与租户配额
--
-- 背景：原有 @RequirePackage(AI_AGENT) 切面解决的是「有没有买 AI 套餐」（权限），
-- 但 SaaS 真正的成本问题是「这个租户这个月能烧多少钱」。大模型按 token 计费，
-- 没有逐次用量记录就无法做配额、定价与成本告警。
--
-- 变更：
--   1) ai_usage_log  —— 每次大模型调用的 token 用量与成本明细
--   2) 索引补齐       —— 报表按「租户 + 时间」聚合，明细表增长最快，索引必须跟上
--
-- 执行方式（对尚未应用本脚本的库执行一次）：
--   mysql -uroot -p wms < wms-backend/db/05-ai-usage.sql
-- ============================================================
USE `wms`;

-- ---------- 1. AI 用量明细 ----------
CREATE TABLE IF NOT EXISTS `ai_usage_log` (
    `id`                BIGINT       NOT NULL COMMENT '主键（雪花ID）',
    `tenant_id`         BIGINT       NOT NULL COMMENT '租户ID',
    `user_id`           BIGINT       DEFAULT NULL COMMENT '操作人',
    `session_id`        VARCHAR(64)  DEFAULT NULL COMMENT '会话ID，用于串联一次对话的多轮调用',
    `model`             VARCHAR(64)  DEFAULT NULL COMMENT '实际使用的模型',
    `scene`             VARCHAR(32)  NOT NULL DEFAULT 'AGENT_CHAT' COMMENT '调用场景',
    `prompt_tokens`     INT          NOT NULL DEFAULT 0 COMMENT '输入 token',
    `completion_tokens` INT          NOT NULL DEFAULT 0 COMMENT '输出 token',
    `total_tokens`      INT          NOT NULL DEFAULT 0 COMMENT '合计 token',
    `cost`              DECIMAL(12,6) NOT NULL DEFAULT 0 COMMENT '估算成本（元）',
    `latency_ms`        INT          DEFAULT NULL COMMENT '调用耗时（毫秒）',
    `success`           TINYINT      NOT NULL DEFAULT 1 COMMENT '1成功 0失败',
    `error_msg`         VARCHAR(500) DEFAULT NULL COMMENT '失败原因',
    `create_time`       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    -- 配额查询与月度报表：WHERE tenant_id = ? AND create_time >= ?
    KEY `idx_tenant_time` (`tenant_id`, `create_time`),
    -- 按天趋势图
    KEY `idx_create_time` (`create_time`),
    -- 按场景分析（哪类调用最耗 token）
    KEY `idx_scene` (`scene`, `create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI 调用用量明细（成本治理基础数据）';

-- ---------- 2. 索引补齐（W4 一并处理）----------
-- 库存按「仓库 + 商品」查询是出库、低库存、统计的高频路径
CREATE INDEX `idx_inventory_wh_goods` ON `inventory` (`warehouse_id`, `goods_id`);

-- 库存流水按「商品 + 时间」查（滞销分析、销量预测）
CREATE INDEX `idx_inv_log_goods_time` ON `inventory_log` (`goods_id`, `create_time`);

-- 出库明细按单据查（出库执行时逐单取明细）
CREATE INDEX `idx_stock_out_item_order` ON `stock_out_item` (`stock_out_id`);

-- 入库明细按单据查
CREATE INDEX `idx_stock_in_item_order` ON `stock_in_item` (`stock_in_id`);

SELECT '05-ai-usage done' AS status;
