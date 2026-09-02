-- ============================================================================
-- 二期 STEP-15 波次拣货：location 表新增坐标字段
-- 适用场景：已用 01-schema.sql 建库的旧环境升级。
-- 新建库（docker-compose 首次启动）直接跑 01-schema.sql 即可，无需本文件。
-- ============================================================================

ALTER TABLE `location`
    ADD COLUMN `coor_x` INT NOT NULL DEFAULT 0 COMMENT '拣货坐标 X（栅格列），波次拣货路径规划用'
    AFTER `status`;

ALTER TABLE `location`
    ADD COLUMN `coor_y` INT NOT NULL DEFAULT 0 COMMENT '拣货坐标 Y（栅格行），波次拣货路径规划用'
    AFTER `coor_x`;
