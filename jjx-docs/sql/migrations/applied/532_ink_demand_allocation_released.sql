-- 任务：dev-20261216-023 修复已调配需求可重复合并调墨（计已调配待领用并释放）
-- 目标：放宽 ink_demand_allocation.status 的 CHECK，允许 RELEASED（调配单撤销/报废时释放的未领用计划分配）。
-- 编号说明：交付前核对 ops.schema.applied 最大号 531、migrations 目录原有最大号 530（2026-12-16），按最大+1 顺延取 532；
--           原编号 530 写入期间账本被他人推进并应用了 531，故顺延，避免低于已应用号。
--           执行前请按 scripts/db-migrate.sh --status 复核，若账本/目录又增长则顺延，不要抢号。
-- 只写不执行：由 Owner 确认并手工备份后，走 scripts/db-migrate.sh 执行；本迁移不写业务数据、不改库存/账本写入路径。
-- 风险：修改 ink_demand_allocation 状态 CHECK 约束（放宽枚举）；执行前需 Owner 手工全库备份（排除 hr_employee）。
-- 回滚（手工，先确认不存在 status='RELEASED' 的分配）：
--   ALTER TABLE ink_demand_allocation DROP CHECK ck_ink_allocation_state;
--   ALTER TABLE ink_demand_allocation
--     ADD CONSTRAINT ck_ink_allocation_state CHECK (status IN ('PLANNED','POSTED'));
-- 幂等：先查 information_schema.TABLE_CONSTRAINTS；旧约束存在则删后重建，可重复执行。
-- risk: medium（修改 ink_demand_allocation 状态 CHECK 约束；执行前需 Owner 手工全库备份，排除 hr_employee）

SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

SET @has_allocation_state_chk := (
  SELECT COUNT(1) FROM information_schema.TABLE_CONSTRAINTS
   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ink_demand_allocation'
     AND CONSTRAINT_NAME = 'ck_ink_allocation_state' AND CONSTRAINT_TYPE = 'CHECK'
);
SET @ddl := IF(@has_allocation_state_chk > 0,
  'ALTER TABLE ink_demand_allocation DROP CHECK ck_ink_allocation_state',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

ALTER TABLE ink_demand_allocation
  ADD CONSTRAINT ck_ink_allocation_state CHECK (status IN ('PLANNED','POSTED','RELEASED'));
