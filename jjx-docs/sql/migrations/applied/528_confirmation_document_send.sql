-- dev-20261216-017：确认书工作台把「生成确认书版本 → 发送确认书」合并为「发送确认书」。
-- 编号说明：ops.schema.applied 最大号 527、migrations 目录最大号 527，本迁移顺延取 528；
--           执行前请按 scripts/db-migrate.sh --status 复核，若账本/目录又增长则顺延，不要抢号。
-- 口径：
--   ① 复用 sales_order_confirmation_document：sent_time/sent_by 记录发送时间与发送人；
--      空值表示旧流程已生成但未发送，旧版本/旧结论文档仍可读取，不删除历史。
--   ② 最新已发送版本 = 本表 sent_time 非空且 version_no 最大的行；回签只接受该版本。
--   ③ 不改 sales_order_customer_receipt 结构（document_id/document_version_no 既有列），不改确认结论口径。
-- 幂等：按 information_schema.COLUMNS 检查列是否存在后动态 ALTER，可重复执行。
-- 回滚（手工）：ALTER TABLE sales_order_confirmation_document DROP COLUMN sent_by, DROP COLUMN sent_time;
-- risk: low（仅新增可空列，不新建表、不写存量业务数据）

SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

SET @has_sent_time := (
  SELECT COUNT(1) FROM information_schema.COLUMNS
   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sales_order_confirmation_document'
     AND COLUMN_NAME = 'sent_time'
);
SET @ddl := IF(@has_sent_time = 0,
  'ALTER TABLE sales_order_confirmation_document ADD COLUMN sent_time datetime(3) NULL COMMENT ''发送时间（空=未发送）''',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @has_sent_by := (
  SELECT COUNT(1) FROM information_schema.COLUMNS
   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sales_order_confirmation_document'
     AND COLUMN_NAME = 'sent_by'
);
SET @ddl := IF(@has_sent_by = 0,
  'ALTER TABLE sales_order_confirmation_document ADD COLUMN sent_by varchar(64) NULL COMMENT ''发送人''',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
