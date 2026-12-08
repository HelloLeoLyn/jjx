-- 任务码 dev-20261208-160：菲林拼版建模（多产品色版行 + 版面位置）与按拼版出片。
-- risk: low —— 只新增 film_imposition / film_imposition_line 两张表，并把 film_copy.film_id 放宽为可空；
--   本文件不 UPDATE / 不 DELETE 任何既有行：既有单产品底片的 film_id 原值保持不变。
-- 幂等：建表 IF NOT EXISTS；列/外键/索引改动前查 information_schema，重复执行不报错。
-- 口径（Owner 2026-12-08 22:31 定）：film_copy.film_id 可空，拼版片以 imposition_id + 各 film_version 表达来源；
--   拼版行冻结自己的 film_version_id + version_no；film_copy_style 仍承载逐片覆盖色版，不改其结构。
SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `film_imposition` (
  `imposition_id` bigint NOT NULL AUTO_INCREMENT COMMENT '拼版ID',
  `imposition_no` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '拼版号 IM-YYMM-####，全域唯一',
  `name` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '拼版名称',
  `status` varchar(16) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/DISABLED，停用后不再出片',
  `lock_version` int NOT NULL DEFAULT '0' COMMENT '乐观锁',
  `remark` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '说明',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '创建人账号',
  `create_time` datetime(3) DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '最后修改人账号',
  `update_time` datetime(3) DEFAULT NULL COMMENT '最后修改时间',
  PRIMARY KEY (`imposition_id`),
  UNIQUE KEY `uk_film_imposition_no` (`imposition_no`),
  KEY `idx_film_imposition_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='菲林拼版（跨产品色版行 + 版面位置）';

CREATE TABLE IF NOT EXISTS `film_imposition_line` (
  `line_id` bigint NOT NULL AUTO_INCREMENT COMMENT '拼版行ID',
  `imposition_id` bigint NOT NULL COMMENT '拼版ID',
  `style_id` bigint NOT NULL COMMENT '色版行ID（style）',
  `film_version_id` bigint NOT NULL COMMENT '该行出片依据的菲林版本ID',
  `version_no` int NOT NULL COMMENT '出片时冻结的版本号 Vn',
  `x` decimal(10,2) NOT NULL DEFAULT '0.00' COMMENT '版面横向位置(mm)',
  `y` decimal(10,2) NOT NULL DEFAULT '0.00' COMMENT '版面纵向位置(mm)',
  `rotation` int NOT NULL DEFAULT '0' COMMENT '旋转角度(0/90/180/270)',
  `sort_no` int NOT NULL DEFAULT '0' COMMENT '拼版排序号',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '创建人账号',
  `create_time` datetime(3) DEFAULT NULL COMMENT '创建时间',
  PRIMARY KEY (`line_id`),
  UNIQUE KEY `uk_film_imposition_line_style` (`imposition_id`,`style_id`),
  KEY `idx_film_imposition_line_imp` (`imposition_id`,`sort_no`),
  KEY `idx_film_imposition_line_style` (`style_id`),
  KEY `idx_film_imposition_line_version` (`film_version_id`),
  CONSTRAINT `fk_film_imposition_line_imp` FOREIGN KEY (`imposition_id`) REFERENCES `film_imposition` (`imposition_id`),
  CONSTRAINT `fk_film_imposition_line_style` FOREIGN KEY (`style_id`) REFERENCES `style` (`style_id`),
  CONSTRAINT `fk_film_imposition_line_version` FOREIGN KEY (`film_version_id`) REFERENCES `film_version` (`version_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='菲林拼版行（产品色版行 + 来源版本 + 版面位置）';

-- 拼版片来源列：可空，仅拼版片回填；既有单产品底片保持 film_id 原值。
SET @has_imposition := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'film_copy' AND COLUMN_NAME = 'imposition_id');
SET @sql := IF(@has_imposition = 0,
  'ALTER TABLE `film_copy` ADD COLUMN `imposition_id` bigint DEFAULT NULL COMMENT ''拼版ID；拼版片 film_id 为空'' AFTER `film_version_id`',
  'DO 0');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @film_nullable := (
  SELECT IS_NULLABLE FROM information_schema.COLUMNS
   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'film_copy' AND COLUMN_NAME = 'film_id');
SET @sql := IF(@film_nullable = 'NO',
  'ALTER TABLE `film_copy` MODIFY COLUMN `film_id` bigint NULL COMMENT ''所属档案ID；拼版片为空，来源见 imposition_id''',
  'DO 0');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @has_imposition_index := (
  SELECT COUNT(*) FROM information_schema.STATISTICS
   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'film_copy' AND INDEX_NAME = 'idx_film_copy_imposition');
SET @sql := IF(@has_imposition_index = 0,
  'ALTER TABLE `film_copy` ADD KEY `idx_film_copy_imposition` (`imposition_id`)',
  'DO 0');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @has_imposition_fk := (
  SELECT COUNT(*) FROM information_schema.TABLE_CONSTRAINTS
   WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'film_copy'
     AND CONSTRAINT_NAME = 'fk_film_copy_imposition');
SET @sql := IF(@has_imposition_fk = 0,
  'ALTER TABLE `film_copy` ADD CONSTRAINT `fk_film_copy_imposition` FOREIGN KEY (`imposition_id`) REFERENCES `film_imposition` (`imposition_id`)',
  'DO 0');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
