-- dev-20261213-017：库存批次明细增加「格内序号」slot_no（1-99，可空；同格唯一）。
-- 编号说明：账本最大号 506、目录最大号 508（507=油墨路由修复、508=库位标准建位，均未执行），
--           本迁移顺延取 509；实施前按 scripts/db-migrate.sh --status 复核。
-- 口径：
--   ① 序号只做找货标识，展示为「库位路径-序号」（如 F区-01架-03层-02格-3）；
--   ② 不写库存流水、不改批次号、不参与先进先出与成本（quantity/cost 字段一律不动）；
--   ③ 旧数据不回填，NULL = 未编号；
--   ④ 同格唯一由 uk_stock_slot(location_id, slot_no) 兜底，MySQL 唯一索引允许多条 NULL；
--   ⑤ 1-99 由 chk_stock_slot 兜底，业务入口另做友好校验。
-- 幂等：先查 information_schema，存在即跳过；可重复执行。
-- 回滚：ALTER TABLE inventory_stock_item DROP INDEX uk_stock_slot, DROP CHECK chk_stock_slot, DROP COLUMN slot_no;
-- risk: low（只加一列 + 一个唯一索引 + 一个 CHECK，不改既有列与数据；执行前 inventory_stock_item 为 0 行）
SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

SET @has_col := (
  SELECT COUNT(1) FROM information_schema.COLUMNS
   WHERE TABLE_SCHEMA = DATABASE()
     AND TABLE_NAME = 'inventory_stock_item'
     AND COLUMN_NAME = 'slot_no'
);
SET @ddl := IF(@has_col = 0,
  'ALTER TABLE inventory_stock_item ADD COLUMN slot_no TINYINT UNSIGNED NULL COMMENT ''格内序号1-99：仅找货标识，不进流水/批次/成本，空=未编号'' AFTER lineage_key',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @has_uk := (
  SELECT COUNT(1) FROM information_schema.STATISTICS
   WHERE TABLE_SCHEMA = DATABASE()
     AND TABLE_NAME = 'inventory_stock_item'
     AND INDEX_NAME = 'uk_stock_slot'
);
SET @ddl := IF(@has_uk = 0,
  'ALTER TABLE inventory_stock_item ADD UNIQUE KEY uk_stock_slot (location_id, slot_no)',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @has_chk := (
  SELECT COUNT(1) FROM information_schema.TABLE_CONSTRAINTS
   WHERE TABLE_SCHEMA = DATABASE()
     AND TABLE_NAME = 'inventory_stock_item'
     AND CONSTRAINT_NAME = 'chk_stock_slot'
);
SET @ddl := IF(@has_chk = 0,
  'ALTER TABLE inventory_stock_item ADD CONSTRAINT chk_stock_slot CHECK (slot_no IS NULL OR (slot_no >= 1 AND slot_no <= 99))',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
