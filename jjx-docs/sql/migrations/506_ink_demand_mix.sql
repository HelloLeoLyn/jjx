-- dev-20261213-009：按需求合并调墨与领用回填的完整性约束。
-- 只写不执行：Owner 授权并手工备份（排除 hr_employee）后经 scripts/db-migrate.sh 执行。
--
-- 设计口径：
--   ① 合并调墨只生成一张调配单（ink_batch 仍是唯一入库凭据），本迁移不新建表、不新增列；
--   ② 合并批次与需求行之间的关联复用 ink_demand_allocation（batch_id + line_id + grams），
--      幂等键是 request_id（合并键 key:lineId、回填键 INK-BF-ledger-line），本迁移不重复建关联表；
--   ③ 领用回填要求“一条 OUT 流水不得重复挂同一需求行”（同一笔领用重复回填=重复计入履约），
--      故补一个库级唯一约束：uk_ink_allocation_ledger_line(ledger_id,line_id)。
--      PLANNED 行 ledger_id 为 NULL，MySQL 唯一索引允许同一需求行存在多条 NULL 计划，不影响合并计划。
-- 幂等：先查 information_schema.STATISTICS，已存在即跳过；可重复执行。
-- 回滚：ALTER TABLE ink_demand_allocation DROP INDEX uk_ink_allocation_ledger_line;
-- risk: low（只加一个唯一索引，不改列、不改数据；执行前 ink_demand_allocation 为 0 行）

SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

SET @has_index := (
  SELECT COUNT(1) FROM information_schema.STATISTICS
   WHERE TABLE_SCHEMA = DATABASE()
     AND TABLE_NAME = 'ink_demand_allocation'
     AND INDEX_NAME = 'uk_ink_allocation_ledger_line'
);
SET @ddl := IF(@has_index = 0,
  'ALTER TABLE ink_demand_allocation ADD UNIQUE KEY uk_ink_allocation_ledger_line (ledger_id,line_id)',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
