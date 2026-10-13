-- ============================================================
-- W4 压测数据准备：为「库存列表 N+1 优化」对比实验造数据
--
-- 背景：wms 库原有 inventory 仅 14 行，pageSize=20 时一页都填不满，
-- N+1 的 3×N+3 条查询与优化后的 4 条查询差别不明显，无法体现真实差距。
-- 本脚本为租户 1001 造出足够规模的数据（1000 条库存）。
--
-- 执行：mysql -uroot -p wms < wms-backend/db/99-benchmark-seed.sql
-- 清理：执行文件末尾 CLEANUP 段
-- ============================================================
USE `wms`;

-- ---------- 1. 压测专用仓库 ----------
INSERT INTO `warehouse` (id, tenant_id, warehouse_code, name, type, address, status, is_deleted, create_time, update_time)
VALUES (9000001, 1001, 'WH-BENCH', '压测专用仓库', 1, 'benchmark', 1, 0, NOW(), NOW())
ON DUPLICATE KEY UPDATE name = VALUES(name);

-- ---------- 2. 20 个库位（location 表无 name 列）----------
INSERT INTO `location` (id, tenant_id, warehouse_id, location_code, type, status, coor_x, coor_y, is_deleted, create_time, update_time)
SELECT 9100000 + n,
       1001,
       9000001,
       CONCAT('LOC-B', LPAD(n, 3, '0')),
       2, 1, n, 1, 0, NOW(), NOW()
FROM (
    SELECT 1 n UNION SELECT 2 UNION SELECT 3 UNION SELECT 4 UNION SELECT 5
    UNION SELECT 6 UNION SELECT 7 UNION SELECT 8 UNION SELECT 9 UNION SELECT 10
    UNION SELECT 11 UNION SELECT 12 UNION SELECT 13 UNION SELECT 14 UNION SELECT 15
    UNION SELECT 16 UNION SELECT 17 UNION SELECT 18 UNION SELECT 19 UNION SELECT 20
) t
ON DUPLICATE KEY UPDATE location_code = VALUES(location_code);

-- ---------- 3. 100 个商品 ----------
INSERT INTO `goods` (id, tenant_id, sku_code, name, spec, unit, safety_stock, status, is_deleted, create_time, update_time)
SELECT 9200000 + n,
       1001,
       CONCAT('SKU-B', LPAD(n, 4, '0')),
       CONCAT('压测商品', n),
       '标准规格',
       '件',
       50,
       1, 0, NOW(), NOW()
FROM (
    SELECT a.n + b.n * 10 + 1 AS n
    FROM (SELECT 0 n UNION SELECT 1 UNION SELECT 2 UNION SELECT 3 UNION SELECT 4
          UNION SELECT 5 UNION SELECT 6 UNION SELECT 7 UNION SELECT 8 UNION SELECT 9) a,
         (SELECT 0 n UNION SELECT 1 UNION SELECT 2 UNION SELECT 3 UNION SELECT 4
          UNION SELECT 5 UNION SELECT 6 UNION SELECT 7 UNION SELECT 8 UNION SELECT 9) b
) nums
ON DUPLICATE KEY UPDATE name = VALUES(name);

-- ---------- 4. 1000 条库存（100 商品 × 10 库位）----------
INSERT INTO `inventory` (id, tenant_id, warehouse_id, location_id, goods_id,
                         quantity, frozen_quantity, version, is_deleted, create_time, update_time)
SELECT 9300000 + ROW_NUMBER() OVER (ORDER BY g.id, l.id),
       1001,
       9000001,
       l.id,
       g.id,
       100 + (g.id % 400),
       0, 0, 0, NOW(), NOW()
FROM `goods` g
JOIN (SELECT id FROM `location` WHERE warehouse_id = 9000001 ORDER BY id LIMIT 10) l
WHERE g.tenant_id = 1001 AND g.id BETWEEN 9200001 AND 9200100
ON DUPLICATE KEY UPDATE quantity = VALUES(quantity);

-- ---------- 5. 验证 ----------
SELECT '压测仓库' AS item, COUNT(*) AS cnt FROM `warehouse` WHERE id = 9000001
UNION ALL SELECT '压测库位',  COUNT(*) FROM `location`  WHERE warehouse_id = 9000001
UNION ALL SELECT '压测商品',  COUNT(*) FROM `goods`     WHERE id BETWEEN 9200001 AND 9200100
UNION ALL SELECT '压测库存',  COUNT(*) FROM `inventory` WHERE warehouse_id = 9000001;

-- ============================================================
-- CLEANUP（压测完成后执行，删除全部压测数据）
-- ============================================================
-- USE `wms`;
-- DELETE FROM `inventory` WHERE warehouse_id = 9000001;
-- DELETE FROM `location`  WHERE warehouse_id = 9000001;
-- DELETE FROM `goods`     WHERE id BETWEEN 9200001 AND 9200100;
-- DELETE FROM `warehouse` WHERE id = 9000001;
