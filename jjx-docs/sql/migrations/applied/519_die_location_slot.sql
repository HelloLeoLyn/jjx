-- dev-20261215-022：刀模位置改造，engineering_die 增加标准库位引用 location_id 与格内序号 slot_no。
-- 编号说明：账本最大号 518、目录最大号 518，本迁移顺延取 519；执行前按 scripts/db-migrate.sh --status 复核。
-- 口径：
--   ① location_id 仅引用 WH-DIE 刀模仓的启用末级位（inventory_storage_location.location_id），NULL=历史未建档；
--   ② slot_no 小格号 1-99，NULL=整个大格；不建 (location_id, slot_no) 唯一约束（同格可放多个不同机种刀模）；
--   ③ 旧 location 文本保留为历史，不再由新流程写入；本迁移不回填、不清空旧文本；
--   ④ 不改库存表、不改其他工程表字段。
-- 幂等：先查 information_schema，存在即跳过；可重复执行。
-- 回滚：ALTER TABLE engineering_die DROP FOREIGN KEY fk_engineering_die_location, DROP CHECK chk_engineering_die_slot, DROP COLUMN slot_no, DROP COLUMN location_id;
-- risk: low（只加两列 + 引用与范围约束，不改既有数据）。
SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

SET @has_location_id := (
  SELECT COUNT(1) FROM information_schema.COLUMNS
   WHERE TABLE_SCHEMA = DATABASE()
     AND TABLE_NAME = 'engineering_die'
     AND COLUMN_NAME = 'location_id'
);
SET @ddl := IF(@has_location_id = 0,
  'ALTER TABLE engineering_die ADD COLUMN location_id BIGINT NULL COMMENT ''标准库位ID（inventory_storage_location.location_id，仅 WH-DIE 启用末级位）'' AFTER detail',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @has_slot_no := (
  SELECT COUNT(1) FROM information_schema.COLUMNS
   WHERE TABLE_SCHEMA = DATABASE()
     AND TABLE_NAME = 'engineering_die'
     AND COLUMN_NAME = 'slot_no'
);
SET @ddl := IF(@has_slot_no = 0,
  'ALTER TABLE engineering_die ADD COLUMN slot_no INT NULL COMMENT ''小格号 1-99，空=整个大格'' AFTER location_id',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @has_fk := (
  SELECT COUNT(1) FROM information_schema.TABLE_CONSTRAINTS
   WHERE TABLE_SCHEMA = DATABASE()
     AND TABLE_NAME = 'engineering_die'
     AND CONSTRAINT_NAME = 'fk_engineering_die_location'
);
SET @ddl := IF(@has_fk = 0,
  'ALTER TABLE engineering_die ADD CONSTRAINT fk_engineering_die_location FOREIGN KEY (location_id) REFERENCES inventory_storage_location(location_id) ON DELETE SET NULL',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @has_chk := (
  SELECT COUNT(1) FROM information_schema.TABLE_CONSTRAINTS
   WHERE TABLE_SCHEMA = DATABASE()
     AND TABLE_NAME = 'engineering_die'
     AND CONSTRAINT_NAME = 'chk_engineering_die_slot'
);
SET @ddl := IF(@has_chk = 0,
  'ALTER TABLE engineering_die ADD CONSTRAINT chk_engineering_die_slot CHECK (slot_no IS NULL OR (slot_no >= 1 AND slot_no <= 99))',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
