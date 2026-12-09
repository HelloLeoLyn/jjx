-- 任务码 dev-20261209-001：拼版图（每张拼版一张，出片强制上传）与版式指纹。
-- 口径（owner 2026-12-09 定）：
--   1）拼版上维护一张拼版图；出片时把 design_file_id 写入 film_copy.design_file_id（实物片自己的图）。
--   2）design_fingerprint = 拼版图绑定时的版式指纹（行色版 style_id + 各行版本 film_version_id
--      + 位置 x/y + 旋转 rotation + 排序 sort_no 的 SHA-256）；保存拼版/出片时重算比对。
--   3）历史拼版片当前 0 张，不做回填；既有行的两列为 NULL，页面显示「无图」。
-- risk: low —— 只对 film_imposition 新增两列可空列，本文件不 UPDATE / DELETE 任何既有行。
-- 幂等：列已存在时跳过；重复执行不报错。
-- 注意：表结构变更须 owner 先备份，由 lead 协调执行；本卡只提交文件，不执行迁移。
SET NAMES utf8mb4;

SET @has_design_file := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'film_imposition'
     AND COLUMN_NAME = 'design_file_id');
SET @sql := IF(@has_design_file = 0,
  'ALTER TABLE `film_imposition` ADD COLUMN `design_file_id` bigint DEFAULT NULL COMMENT ''拼版图附件ID（sys_attachment.id）；出片写入 film_copy.design_file_id'' AFTER `status`',
  'DO 0');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @has_design_fingerprint := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'film_imposition'
     AND COLUMN_NAME = 'design_fingerprint');
SET @sql := IF(@has_design_fingerprint = 0,
  'ALTER TABLE `film_imposition` ADD COLUMN `design_fingerprint` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT ''拼版图绑定时的版式指纹（SHA-256，小写十六进制）；与当前行不一致即「待更新」'' AFTER `design_file_id`',
  'DO 0');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SELECT
  (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'film_imposition'
      AND COLUMN_NAME IN ('design_file_id','design_fingerprint')) AS design_columns,
  (SELECT COUNT(*) FROM film_imposition) AS impositions;
