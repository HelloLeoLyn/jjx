-- dev-20261216-023：修正 ink_demand_allocation 状态约束（允许 RELEASED）。
-- 背景：532_ink_demand_allocation_released.sql 的守卫用了错误名字 ck_ink_allocation_state，而 505 建的是
--       chk_ink_allocation_state；532 因此没有删掉旧约束，又新增了一个 ck_...，两个 CHECK 同时生效时
--       status='RELEASED' 仍会被旧约束拒绝。本迁移把旧 chk_、重复 ck_ 都删掉，重建为唯一的 chk_ink_allocation_state。
-- 编号说明：核对 ops.schema.applied 最大号与 migrations/applied 最大号均为 532，本迁移顺延取 533；
--           执行前请按 scripts/db-migrate.sh --status 复核，若账本/目录又增长则顺延，不要抢号。
-- 幂等：按 information_schema 判断 chk_/ck_ 存在才 DROP，再 ADD 唯一的 chk_ink_allocation_state；可重复执行。
-- 只写不执行：由 Owner 确认并手工备份后走 scripts/db-migrate.sh 执行；本迁移只改约束、不写业务数据。
-- 回滚（手工，先确认不存在 status='RELEASED' 的分配）：
--   ALTER TABLE ink_demand_allocation DROP CHECK chk_ink_allocation_state;
--   ALTER TABLE ink_demand_allocation ADD CONSTRAINT chk_ink_allocation_state CHECK (status IN ('PLANNED','POSTED'));
-- risk: medium（修改 ink_demand_allocation 的 CHECK 约束；执行前需 Owner 手工全库备份，排除 hr_employee）

SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

SET @has_chk := (
  SELECT COUNT(1) FROM information_schema.TABLE_CONSTRAINTS
   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ink_demand_allocation'
     AND CONSTRAINT_NAME = 'chk_ink_allocation_state' AND CONSTRAINT_TYPE = 'CHECK'
);
SET @ddl := IF(@has_chk > 0,
  'ALTER TABLE ink_demand_allocation DROP CHECK chk_ink_allocation_state',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @has_ck := (
  SELECT COUNT(1) FROM information_schema.TABLE_CONSTRAINTS
   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ink_demand_allocation'
     AND CONSTRAINT_NAME = 'ck_ink_allocation_state' AND CONSTRAINT_TYPE = 'CHECK'
);
SET @ddl := IF(@has_ck > 0,
  'ALTER TABLE ink_demand_allocation DROP CHECK ck_ink_allocation_state',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

ALTER TABLE ink_demand_allocation
  ADD CONSTRAINT chk_ink_allocation_state CHECK (status IN ('PLANNED','POSTED','RELEASED'));
