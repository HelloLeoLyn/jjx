-- 476_ink_batch_no.sql
-- 任务码：dev-20261209-026
-- 目的：油墨调配新增自动生成、只读、唯一的「调配单号」INK-yyMM-####（如 INK-2612-0001）；
--       按 create_time 顺序为历史行回填，并登记同月重置的编号规则。
-- 影响：仅 ink_batch 增加 batch_no 列与唯一索引；只回填本表，不改 ink_usage / ink_batch_material。
-- 幂等：是（列/索引/配置不存在才创建；回填只处理 batch_no IS NULL）。
-- 回滚：先确认无业务依赖，再 DROP INDEX uk_ink_batch_batch_no、DROP COLUMN batch_no，
--       并删除 sys_config 中 config_key='biz_no_rule.INK_BATCH' 的行。
SET NAMES utf8mb4;

-- 1）加列：先允许 NULL 以便回填，回填后收紧为 NOT NULL。
SET @ddl = IF(
  EXISTS(SELECT 1 FROM information_schema.COLUMNS
         WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='ink_batch' AND COLUMN_NAME='batch_no'),
  'SELECT 1',
  'ALTER TABLE ink_batch ADD COLUMN batch_no varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL COMMENT ''调配单号 INK-yyMM-####，创建时生成，只读'' AFTER batch_id');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 2）按 create_time 顺序回填：同一 yyMM 月份内从 0001 起编，同一时间用 batch_id 稳定排序。
CREATE TEMPORARY TABLE tmp_ink_batch_no AS
SELECT batch_id,
       CONCAT('INK-', DATE_FORMAT(create_time, '%y%m'), '-',
              LPAD(ROW_NUMBER() OVER (PARTITION BY DATE_FORMAT(create_time, '%y%m')
                                      ORDER BY create_time, batch_id), 4, '0')) AS batch_no
FROM ink_batch
WHERE batch_no IS NULL;

UPDATE ink_batch b
JOIN tmp_ink_batch_no t ON t.batch_id = b.batch_id
   SET b.batch_no = t.batch_no;

DROP TEMPORARY TABLE tmp_ink_batch_no;

ALTER TABLE ink_batch
  MODIFY COLUMN batch_no varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci
  NOT NULL COMMENT '调配单号 INK-yyMM-####，创建时生成，只读';

-- 3）唯一索引：单号全局唯一。
SET @ddl = IF(
  EXISTS(SELECT 1 FROM information_schema.STATISTICS
         WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='ink_batch' AND INDEX_NAME='uk_ink_batch_batch_no'),
  'SELECT 1',
  'ALTER TABLE ink_batch ADD UNIQUE KEY uk_ink_batch_batch_no (batch_no)');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 4）编号规则：前缀 INK-，yyMM + '-'，4 位月流水，MONTHLY 重置；与 PRINT_FILM 等既有规则同一套。
INSERT INTO sys_config(config_key, config_value, config_name, config_group, remark, sort_order, is_active)
SELECT 'biz_no_rule.INK_BATCH',
       '{"prefix":"INK-","dateFormat":"yyMM''-''","digits":4,"startValue":1,"resetCycle":"MONTHLY"}',
       '油墨调配单号', 'biz_no_rule', 'INK-+yyMM+4位月流水', 85, 1
WHERE NOT EXISTS (SELECT 1 FROM sys_config WHERE config_key = 'biz_no_rule.INK_BATCH');

-- 5）执行校对：总行数与已编号行数应一致（回填 0 行时两者均为 0）。
SELECT COUNT(*) AS ink_batch_rows, SUM(batch_no IS NOT NULL) AS numbered_rows FROM ink_batch;
