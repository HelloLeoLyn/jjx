-- dev-20261217-021：销售订单新增提交生产状态/时间/操作人/预警留存字段，并兼容回填已有 PLAN 的订单。
-- 表：sales_order（新增列，不建新表）；不改变库存/预占，不创建计划或工单。
-- 兼容：历史上已由旧流程生成活动 PLAN 的订单，回填为“已提交生产”，时间/操作人取最早 PLAN 创建记录。
-- 幂等：列不存在才 ADD；回填只处理 production_submit_status=0 且存在 PLAN 的订单。
-- 回滚（手工）：UPDATE sales_order SET production_submit_status=0, production_submit_time=NULL,
--   production_submit_by=NULL, production_submit_warnings=NULL WHERE production_submit_status=1; 并按需 DROP COLUMN。
-- risk: high（含结构变更 + 兼容回填 UPDATE；执行前使用当日手工全库备份）
SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

SET @c = (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='sales_order' AND column_name='production_submit_status');
SET @sql = IF(@c=0,
  'ALTER TABLE sales_order ADD COLUMN production_submit_status TINYINT NOT NULL DEFAULT 0 COMMENT ''提交生产状态：0未提交/1已提交（dev-20261217-021）'' AFTER produced_quantity',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c = (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='sales_order' AND column_name='production_submit_time');
SET @sql = IF(@c=0,
  'ALTER TABLE sales_order ADD COLUMN production_submit_time DATETIME NULL COMMENT ''提交生产时间（dev-20261217-021）'' AFTER production_submit_status',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c = (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='sales_order' AND column_name='production_submit_by');
SET @sql = IF(@c=0,
  'ALTER TABLE sales_order ADD COLUMN production_submit_by VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL COMMENT ''提交生产操作人账号（dev-20261217-021）'' AFTER production_submit_time',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c = (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='sales_order' AND column_name='production_submit_warnings');
SET @sql = IF(@c=0,
  'ALTER TABLE sales_order ADD COLUMN production_submit_warnings TEXT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL COMMENT ''提交生产即时预警留存（JSON，dev-20261217-021）'' AFTER production_submit_by',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 兼容旧流程：已有 PLAN 的订单视为已提交生产（只看最早 PLAN 的创建时间/操作人）。
UPDATE sales_order o
SET o.production_submit_status = 1,
    o.production_submit_time = COALESCE(o.production_submit_time,
      (SELECT MIN(p.create_time) FROM production_order p
        WHERE p.sales_order_id = o.order_id AND p.order_type = 'PLAN')),
    o.production_submit_by = COALESCE(o.production_submit_by,
      (SELECT p.create_by FROM production_order p
        WHERE p.sales_order_id = o.order_id AND p.order_type = 'PLAN'
        ORDER BY p.order_id LIMIT 1))
WHERE o.deleted = 0 AND o.production_submit_status = 0
  AND EXISTS (SELECT 1 FROM production_order p
    WHERE p.sales_order_id = o.order_id AND p.order_type = 'PLAN');

SELECT 'after' AS phase, COUNT(*) AS submitted_orders
FROM sales_order WHERE production_submit_status = 1 AND deleted = 0;
