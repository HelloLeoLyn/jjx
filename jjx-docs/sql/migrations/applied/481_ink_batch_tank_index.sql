-- 481_ink_batch_tank_index.sql
-- 任务码：dev-20261209-029
-- 目的：油墨调配罐号允许同位置历史批次并存；唯一性改为业务规则「同一油墨位置同时只能有一个可用批次」。
-- 影响：仅 ink_batch 索引：删除 uk_ink_batch_tank，新增普通索引 idx_ink_batch_tank(tank_no)；不改列、不改数据。
-- 幂等：是（唯一索引存在才删除；普通索引不存在才新增）。
-- 回滚：先确认 tank_no 无重复行，再 DROP INDEX idx_ink_batch_tank、ADD UNIQUE KEY uk_ink_batch_tank(tank_no)。
SET NAMES utf8mb4;

-- 1）删除罐号唯一索引：同位置换墨后旧批次（用完/作废）不再占用罐号。
SET @ddl = IF(
  EXISTS(SELECT 1 FROM information_schema.STATISTICS
         WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='ink_batch' AND INDEX_NAME='uk_ink_batch_tank'),
  'ALTER TABLE ink_batch DROP INDEX uk_ink_batch_tank',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 2）罐号普通索引：业务校验与并发加锁仍按位置检索。
SET @ddl = IF(
  EXISTS(SELECT 1 FROM information_schema.STATISTICS
         WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='ink_batch' AND INDEX_NAME='idx_ink_batch_tank'),
  'SELECT 1',
  'ALTER TABLE ink_batch ADD INDEX idx_ink_batch_tank (tank_no)');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 3）执行校对：tank_no 上应只剩普通索引 idx_ink_batch_tank（NON_UNIQUE=1）。
SELECT INDEX_NAME, NON_UNIQUE, SEQ_IN_INDEX, COLUMN_NAME
FROM information_schema.STATISTICS
WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='ink_batch' AND COLUMN_NAME='tank_no'
ORDER BY INDEX_NAME, SEQ_IN_INDEX;
