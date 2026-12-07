-- 457_film_copy_version_identity.sql
-- 任务：dev-20261207-005（按菲林版本出片与晒版覆盖样式）
-- 目的：film_copy 记录出片依据的菲林版本身份，实体片可追溯到版本；实际样式与版本号仍以
--       content_snapshot 冻结内容为准，本列只做身份索引，不构成第二真源。
-- 历史：存量实体片不回填（film_version_id 保持 NULL），旧 FILM 快照由 FilmEngineeringService 继续解释。
-- 幂等：列/索引/外键均先查 information_schema，重复执行不报错；不改历史行。
-- 执行：由 lead 在手工全库备份后通过 scripts/db-migrate.sh 执行；本文件由作者只写不执行。
-- risk: medium（表结构变更）
SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

SET @has_column = (SELECT COUNT(*) FROM information_schema.COLUMNS
                    WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='film_copy' AND COLUMN_NAME='film_version_id');
SET @ddl = IF(@has_column=0,
  'ALTER TABLE film_copy ADD COLUMN film_version_id BIGINT NULL COMMENT ''出片依据的菲林版本ID；历史片为空，样式以 content_snapshot 为准''',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @has_index = (SELECT COUNT(*) FROM information_schema.STATISTICS
                   WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='film_copy' AND INDEX_NAME='idx_film_copy_version');
SET @ddl = IF(@has_index=0,
  'ALTER TABLE film_copy ADD INDEX idx_film_copy_version(film_version_id)',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @has_fk = (SELECT COUNT(*) FROM information_schema.TABLE_CONSTRAINTS
                WHERE CONSTRAINT_SCHEMA=DATABASE() AND TABLE_NAME='film_copy'
                  AND CONSTRAINT_NAME='fk_film_copy_version');
SET @ddl = IF(@has_fk=0,
  'ALTER TABLE film_copy ADD CONSTRAINT fk_film_copy_version FOREIGN KEY(film_version_id) REFERENCES film_version(version_id)',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 回查（film_version_id 列存在；历史片计数保持不变）
SELECT COUNT(*) AS version_column,
       (SELECT COUNT(*) FROM film_copy WHERE film_version_id IS NOT NULL) AS version_copies
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='film_copy' AND COLUMN_NAME='film_version_id';
