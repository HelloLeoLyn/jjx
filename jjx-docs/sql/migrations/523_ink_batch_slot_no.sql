-- dev-20261216-003：油墨位支持小格号序号与位置选择优化。
-- 编号说明：ops.schema.applied 最大号 522、migrations 目录最大号 522，本迁移顺延取 523；
--           执行前按 scripts/db-migrate.sh --status 复核。
-- 口径：
--   ① ink_batch.slot_no 1-99，NULL=占整格（与刀模一致）；同一位置同一序号只允许一个 AVAILABLE 批次，
--      空序号按 0 参与唯一；整格与按序号批次之间的互斥由服务层校验（唯一索引无法跨序号表达）。
--   ② ink_location.capacity 由固定 1 放宽为 1-99，现有记录统一改为 99（一格最多 99 罐/序号）；
--      业务校验以 slot_no 1-99 为准。
--   ③ 视图 ink_location_occupancy 带出 slot_no 与整格标记 whole_slot；移库表 ink_location_move
--      增加 from_slot/to_slot，历史记录为空表示整格。
--   ④ 当前 ink_batch 0 条，旧数据不回填；NULL 即整格。不改账本/库存/需求写入路径，不改色号档案。
-- 幂等：列/索引/约束先查 information_schema；视图 OR REPLACE；可重复执行。
-- 回滚：确认不存在同位置多可用批次后，
--       ALTER TABLE ink_batch DROP INDEX uk_ink_active_location_slot, DROP CHECK chk_ink_batch_slot,
--         DROP COLUMN active_slot_no, DROP COLUMN slot_no, ADD UNIQUE KEY uk_ink_active_location(active_location_code);
--       ALTER TABLE ink_location DROP CHECK chk_ink_location_capacity_range,
--         ADD CONSTRAINT chk_ink_location_capacity CHECK (capacity=1);
--       ALTER TABLE ink_location_move DROP COLUMN from_slot, DROP COLUMN to_slot;
--       并按 501 原文重建 ink_location_occupancy。
-- risk: high（修改 ink_batch 唯一约束/生成列、ink_location CHECK 并批量 UPDATE 48 行；执行前必备份）。
SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

-- ① ink_batch 小格号列
SET @has_slot_no := (
  SELECT COUNT(1) FROM information_schema.COLUMNS
   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ink_batch' AND COLUMN_NAME = 'slot_no'
);
SET @ddl := IF(@has_slot_no = 0,
  'ALTER TABLE ink_batch ADD COLUMN slot_no INT NULL COMMENT ''小格号 1-99，空=整个大格'' AFTER location_id',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @has_slot_chk := (
  SELECT COUNT(1) FROM information_schema.TABLE_CONSTRAINTS
   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ink_batch' AND CONSTRAINT_NAME = 'chk_ink_batch_slot'
);
SET @ddl := IF(@has_slot_chk = 0,
  'ALTER TABLE ink_batch ADD CONSTRAINT chk_ink_batch_slot CHECK (slot_no IS NULL OR (slot_no >= 1 AND slot_no <= 99))',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ② 可用批次占用键：同一位置 + 同一序号（空序号按 0）唯一
SET @has_active_slot := (
  SELECT COUNT(1) FROM information_schema.COLUMNS
   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ink_batch' AND COLUMN_NAME = 'active_slot_no'
);
SET @ddl := IF(@has_active_slot = 0,
  'ALTER TABLE ink_batch ADD COLUMN active_slot_no INT GENERATED ALWAYS AS (CASE WHEN status = ''AVAILABLE'' THEN COALESCE(slot_no, 0) ELSE NULL END) STORED',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @has_old_uk := (
  SELECT COUNT(1) FROM information_schema.STATISTICS
   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ink_batch' AND INDEX_NAME = 'uk_ink_active_location'
);
SET @ddl := IF(@has_old_uk > 0,
  'ALTER TABLE ink_batch DROP INDEX uk_ink_active_location',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @has_new_uk := (
  SELECT COUNT(1) FROM information_schema.STATISTICS
   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ink_batch' AND INDEX_NAME = 'uk_ink_active_location_slot'
);
SET @ddl := IF(@has_new_uk = 0,
  'ALTER TABLE ink_batch ADD UNIQUE KEY uk_ink_active_location_slot (active_location_code, active_slot_no)',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ③ ink_location 容量 1-99，现有记录统一 99
SET @has_old_capacity_chk := (
  SELECT COUNT(1) FROM information_schema.TABLE_CONSTRAINTS
   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ink_location' AND CONSTRAINT_NAME = 'chk_ink_location_capacity'
);
SET @ddl := IF(@has_old_capacity_chk > 0,
  'ALTER TABLE ink_location DROP CHECK chk_ink_location_capacity',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

ALTER TABLE ink_location MODIFY COLUMN capacity INT NOT NULL DEFAULT 99;
UPDATE ink_location SET capacity = 99 WHERE capacity <> 99;

SET @has_new_capacity_chk := (
  SELECT COUNT(1) FROM information_schema.TABLE_CONSTRAINTS
   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ink_location' AND CONSTRAINT_NAME = 'chk_ink_location_capacity_range'
);
SET @ddl := IF(@has_new_capacity_chk = 0,
  'ALTER TABLE ink_location ADD CONSTRAINT chk_ink_location_capacity_range CHECK (capacity >= 1 AND capacity <= 99)',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ④ 占用视图带出序号与整格标记
CREATE OR REPLACE VIEW ink_location_occupancy AS
SELECT p.location_id AS location_id,
       b.batch_id AS batch_id,
       b.slot_no AS slot_no,
       CASE WHEN b.slot_no IS NULL THEN 1 ELSE 0 END AS whole_slot
  FROM ink_location p
  JOIN ink_batch b ON b.location_id = p.location_id AND b.status = 'AVAILABLE';

-- ⑤ 移库记录带出原/目标序号
SET @has_from_slot := (
  SELECT COUNT(1) FROM information_schema.COLUMNS
   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ink_location_move' AND COLUMN_NAME = 'from_slot'
);
SET @ddl := IF(@has_from_slot = 0,
  'ALTER TABLE ink_location_move ADD COLUMN from_slot INT NULL COMMENT ''原序号 1-99，空=整格'' AFTER from_code',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @has_to_slot := (
  SELECT COUNT(1) FROM information_schema.COLUMNS
   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ink_location_move' AND COLUMN_NAME = 'to_slot'
);
SET @ddl := IF(@has_to_slot = 0,
  'ALTER TABLE ink_location_move ADD COLUMN to_slot INT NULL COMMENT ''目标序号 1-99，空=整格'' AFTER to_code',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
