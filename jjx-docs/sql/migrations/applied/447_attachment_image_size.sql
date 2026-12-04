-- 447_attachment_image_size.sql
-- 任务：dev-20261204-004
-- 目的：sys_attachment 增加图片宽高（像素），供工程图片库显示；非图片留空。
-- 幂等：先查 information_schema，再执行 ADD COLUMN；不改业务数据。
-- risk: medium（表结构变更，执行前已有全库备份 jjx_erp_db_backup_20261204-1502.sql）
SET @has_width = (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='sys_attachment' AND COLUMN_NAME='image_width');
SET @sql_width = IF(@has_width=0, 'ALTER TABLE sys_attachment ADD COLUMN image_width INT NULL COMMENT ''图片宽度(px)''', 'SELECT 1');
PREPARE stmt_width FROM @sql_width;
EXECUTE stmt_width;
DEALLOCATE PREPARE stmt_width;

SET @has_height = (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='sys_attachment' AND COLUMN_NAME='image_height');
SET @sql_height = IF(@has_height=0, 'ALTER TABLE sys_attachment ADD COLUMN image_height INT NULL COMMENT ''图片高度(px)''', 'SELECT 1');
PREPARE stmt_height FROM @sql_height;
EXECUTE stmt_height;
DEALLOCATE PREPARE stmt_height;
