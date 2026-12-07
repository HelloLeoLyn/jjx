-- 任务码：dev-20261207-004
-- 工艺路线印刷行改为只选样式：提交/审批时按样式自动推导唯一已发布菲林版本，并把
-- versionId/versionNo/版本快照冻结在路线行。草稿不写版本，历史行保持原快照与 NULL。
-- 回退：回退代码即可；三列可保留（新代码不再写入），不删除历史行，也不回填旧行。
-- 本文件幂等，可重复执行；只加列，不改任何历史数据。
SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

SET @ddl = IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE()
    AND TABLE_NAME='engineering_routing_item' AND COLUMN_NAME='film_version_id')=0,
 'ALTER TABLE engineering_routing_item ADD COLUMN film_version_id BIGINT NULL COMMENT ''提交/审批冻结的菲林版本ID；草稿与历史行为NULL'' AFTER film_style_json',
 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE()
    AND TABLE_NAME='engineering_routing_item' AND COLUMN_NAME='film_version_no')=0,
 'ALTER TABLE engineering_routing_item ADD COLUMN film_version_no INT NULL COMMENT ''冻结菲林版本号，展示用；真源为版本快照'' AFTER film_version_id',
 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE()
    AND TABLE_NAME='engineering_routing_item' AND COLUMN_NAME='film_version_json')=0,
 'ALTER TABLE engineering_routing_item ADD COLUMN film_version_json JSON NULL COMMENT ''冻结的FILM_VERSION快照（model/versionId/versionNo/styles）'' AFTER film_version_no',
 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
