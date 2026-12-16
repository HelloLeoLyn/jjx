-- dev-20261216-011：油墨调配「作废」拆分为「撤销调配」与「报废」。
-- 编号说明：ops.schema.applied 最大号 525、migrations 目录最大号 525，本迁移顺延取 526；
--           执行前请按 scripts/db-migrate.sh --status 复核，若账本/目录又增长则顺延，不要抢号。
-- 口径（Owner 已定）：
--   ① 新增 CANCELLED 状态表示「撤销调配」：只在未领用、未实际投料且原料出库可红冲时使用；
--      同事务红冲原料出库（退回原批次/库位）与油墨入库（REVERSE），保留原单与原流水；
--   ② 报废沿用 VOID + WRITE_OFF，原料不退；撤销与报废互斥；
--   ③ ink_batch 生成列 active_location_code/active_slot_no 仅对 AVAILABLE 生效，CANCELLED 自动释放位置占用；
--   ④ 只放宽状态 CHECK，不动库存/账本写入路径，不写业务数据、不新增菜单权限。
-- 幂等：先查 information_schema.TABLE_CONSTRAINTS；旧约束存在则删后重建，可重复执行。
-- 回滚（手工）：确认 ink_batch 无 CANCELLED 记录后，
--   ALTER TABLE ink_batch DROP CHECK ck_ink_batch_status,
--   ADD CONSTRAINT ck_ink_batch_status CHECK (status IN ('AVAILABLE','EXHAUSTED','VOID'));
-- risk: medium（修改 ink_batch 状态 CHECK 约束；执行前需 Owner 手工全库备份，排除 hr_employee）

SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

SET @has_ink_status_chk := (
  SELECT COUNT(1) FROM information_schema.TABLE_CONSTRAINTS
   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ink_batch'
     AND CONSTRAINT_NAME = 'ck_ink_batch_status' AND CONSTRAINT_TYPE = 'CHECK'
);
SET @ddl := IF(@has_ink_status_chk > 0,
  'ALTER TABLE ink_batch DROP CHECK ck_ink_batch_status',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

ALTER TABLE ink_batch
  ADD CONSTRAINT ck_ink_batch_status CHECK (status IN ('AVAILABLE','EXHAUSTED','VOID','CANCELLED'));
