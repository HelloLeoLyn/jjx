-- dev-20261217-003：打样用墨来源/轮次/工序、部分退回关联原领用。
-- 只写文件，不执行；Owner 明确授权并手工备份（排除 hr_employee）后经 db-migrate.sh 执行。
-- ink_usage 仍是只增不改的用墨流水：退回作为一条新的 RETURN 记录引用原 USE 记录，不改原记录。
-- ink_ledger 仍只由 InkLedgerService 写入；回退流水用 transaction_type=RETURN + return_of 关联原流水。
-- ink_demand 增加打样轮次/工序来源，用于核实归属与按轮次关闭释放预占。
SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

-- ink_usage：打样用墨不占用生产工单字段（order_id 允许为空），来源显式区分生产/打样。
SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='ink_usage' AND column_name='order_id' AND is_nullable='NO'),
  'ALTER TABLE ink_usage MODIFY COLUMN order_id BIGINT NULL COMMENT ''生产工单（打样来源为空）''',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl = IF(NOT EXISTS(SELECT 1 FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='ink_usage' AND column_name='usage_kind'),
  'ALTER TABLE ink_usage ADD COLUMN usage_kind VARCHAR(16) NOT NULL DEFAULT ''USE'' COMMENT ''USE领用/RETURN退回''',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl = IF(NOT EXISTS(SELECT 1 FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='ink_usage' AND column_name='return_of_usage_id'),
  'ALTER TABLE ink_usage ADD COLUMN return_of_usage_id BIGINT NULL COMMENT ''退回关联的原领用记录''',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl = IF(NOT EXISTS(SELECT 1 FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='ink_usage' AND column_name='source_type'),
  'ALTER TABLE ink_usage ADD COLUMN source_type VARCHAR(32) NOT NULL DEFAULT ''PRODUCTION_ORDER'' COMMENT ''来源类型：PRODUCTION_ORDER/ENGINEERING_SAMPLE''',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl = IF(NOT EXISTS(SELECT 1 FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='ink_usage' AND column_name='source_id'),
  'ALTER TABLE ink_usage ADD COLUMN source_id BIGINT NULL COMMENT ''来源单据ID''',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl = IF(NOT EXISTS(SELECT 1 FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='ink_usage' AND column_name='source_no'),
  'ALTER TABLE ink_usage ADD COLUMN source_no VARCHAR(64) NULL COMMENT ''来源单号快照''',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl = IF(NOT EXISTS(SELECT 1 FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='ink_usage' AND column_name='source_round_no'),
  'ALTER TABLE ink_usage ADD COLUMN source_round_no INT NULL COMMENT ''打样来源轮次''',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl = IF(NOT EXISTS(SELECT 1 FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='ink_usage' AND column_name='source_process_id'),
  'ALTER TABLE ink_usage ADD COLUMN source_process_id BIGINT NULL COMMENT ''打样来源印刷工序''',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl = IF(NOT EXISTS(SELECT 1 FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='ink_usage' AND column_name='demand_line_id'),
  'ALTER TABLE ink_usage ADD COLUMN demand_line_id BIGINT NULL COMMENT ''关联打样需求行''',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl = IF(NOT EXISTS(SELECT 1 FROM information_schema.statistics
  WHERE table_schema=DATABASE() AND table_name='ink_usage' AND index_name='idx_ink_usage_source'),
  'ALTER TABLE ink_usage ADD KEY idx_ink_usage_source(source_type,source_id,source_round_no,source_process_id)',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl = IF(NOT EXISTS(SELECT 1 FROM information_schema.statistics
  WHERE table_schema=DATABASE() AND table_name='ink_usage' AND index_name='idx_ink_usage_return'),
  'ALTER TABLE ink_usage ADD KEY idx_ink_usage_return(return_of_usage_id)',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl = IF(NOT EXISTS(SELECT 1 FROM information_schema.statistics
  WHERE table_schema=DATABASE() AND table_name='ink_usage' AND index_name='idx_ink_usage_demand_line'),
  'ALTER TABLE ink_usage ADD KEY idx_ink_usage_demand_line(demand_line_id)',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ink_demand：打样需求保存真实轮次和印刷工序，用于归属核实与按轮次关闭释放。
SET @ddl = IF(NOT EXISTS(SELECT 1 FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='ink_demand' AND column_name='source_round_no'),
  'ALTER TABLE ink_demand ADD COLUMN source_round_no INT NULL COMMENT ''打样来源轮次''',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl = IF(NOT EXISTS(SELECT 1 FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='ink_demand' AND column_name='source_process_id'),
  'ALTER TABLE ink_demand ADD COLUMN source_process_id BIGINT NULL COMMENT ''打样来源印刷工序''',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl = IF(NOT EXISTS(SELECT 1 FROM information_schema.statistics
  WHERE table_schema=DATABASE() AND table_name='ink_demand' AND index_name='idx_ink_demand_sample'),
  'ALTER TABLE ink_demand ADD KEY idx_ink_demand_sample(source_type,source_id,source_round_no,source_process_id)',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ink_ledger：退回流水关联原领用流水（不把原 OUT 标记为已红冲）。
SET @ddl = IF(NOT EXISTS(SELECT 1 FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='ink_ledger' AND column_name='return_of'),
  'ALTER TABLE ink_ledger ADD COLUMN return_of BIGINT NULL COMMENT ''退回关联的原领用流水''',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl = IF(NOT EXISTS(SELECT 1 FROM information_schema.statistics
  WHERE table_schema=DATABASE() AND table_name='ink_ledger' AND index_name='idx_ink_ledger_return'),
  'ALTER TABLE ink_ledger ADD KEY idx_ink_ledger_return(return_of)',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 账本类型 CHECK 增加 RETURN（保留既有类型；可重跑）。
SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.table_constraints
  WHERE table_schema=DATABASE() AND table_name='ink_ledger' AND constraint_name='ck_ink_ledger_type' AND constraint_type='CHECK')
  AND NOT EXISTS(SELECT 1 FROM information_schema.check_constraints
  WHERE constraint_schema=DATABASE() AND constraint_name='ck_ink_ledger_type' AND check_clause LIKE '%RETURN%'),
  'ALTER TABLE ink_ledger DROP CHECK ck_ink_ledger_type',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl = IF(NOT EXISTS(SELECT 1 FROM information_schema.table_constraints
  WHERE table_schema=DATABASE() AND table_name='ink_ledger' AND constraint_name='ck_ink_ledger_type' AND constraint_type='CHECK'),
  'ALTER TABLE ink_ledger ADD CONSTRAINT ck_ink_ledger_type CHECK (transaction_type IN (''IN'',''OUT'',''WRITE_OFF'',''ADJUST'',''REVERSE'',''RETURN''))',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
