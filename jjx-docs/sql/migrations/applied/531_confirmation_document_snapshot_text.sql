-- dev-20261216-024：修复发送确认书“确认书版本校验失败”。
-- 根因：sales_order_confirmation_document.snapshot_json 为 MySQL JSON 列，写入时 MySQL 会规范化
--       键顺序/空白；保存的 sha256 是原始 JSON 字符串的哈希，读取后对规范化文本重算哈希必不一致。
-- 编号说明：核对时 ops.schema.applied 最大号 529、migrations 目录最大号 530（530 为其他任务待执行文件），
--           本迁移顺延取 531；执行前按 scripts/db-migrate.sh --status 复核，若目录/账本又增长则顺延。
-- 口径：
--   ① snapshot_json 从 JSON 改为 LONGTEXT（utf8mb4_unicode_ci），原样保存 OrderConfirmationDocumentService
--      生成的 JSON 字符串，sha256 始终按保存的列文本计算；读取不再经过 MySQL JSON 规范化。
--   ② 历史行：JSON 列已丢弃原始字符串，无法还原原始哈希；迁移时对“当前列文本的 SHA-256 ≠ 已存 sha256”的行
--      明确重算 sha256 = SHA2(snapshot_json,256) 并输出重算行数，使历史版本可读（不静默损坏）。
--      本次执行前核对表内 0 行，无历史哈希需要重算；如他库有历史行，输出行数即为重算留痕。
--   ③ 不改 sent_time/sent_by、不改确认图/确认结论/客户回签业务规则；历史版本保留。
-- 幂等：按 information_schema.COLUMNS 判断列类型，仅当 DATA_TYPE='json' 时 MODIFY；
--       哈希重算仅更新不一致行，可重复执行。
-- 回滚（手工）：旧 sha256 无法从 JSON 规范化文本反推，更新后不可恢复；且改回 JSON 会再次规范化并破坏哈希，
--               禁止直接把本列改回 JSON；如需回退请使用执行前手工全库备份（已排除 hr_employee）。
-- risk: high（MODIFY 列类型 + 批量重算历史 sha256；执行前需 Owner 手工全库备份，排除 hr_employee）

SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

SET @snapshot_type := (
  SELECT DATA_TYPE FROM information_schema.COLUMNS
   WHERE TABLE_SCHEMA = DATABASE()
     AND TABLE_NAME = 'sales_order_confirmation_document'
     AND COLUMN_NAME = 'snapshot_json'
);
SET @ddl := IF(@snapshot_type = 'json',
  'ALTER TABLE sales_order_confirmation_document MODIFY COLUMN snapshot_json LONGTEXT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT ''确认书冻结快照（原始 JSON 字符串，sha256 按本列文本计算）''',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SELECT COUNT(*) AS legacy_rows_before_hash_update
  FROM sales_order_confirmation_document
 WHERE sha256 <> SHA2(snapshot_json, 256);
UPDATE sales_order_confirmation_document
   SET sha256 = SHA2(snapshot_json, 256)
 WHERE sha256 <> SHA2(snapshot_json, 256);
SELECT ROW_COUNT() AS legacy_sha256_recomputed;
SELECT COUNT(*) AS confirmation_document_rows
  FROM sales_order_confirmation_document;
