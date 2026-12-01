-- 菲林拼版层 + 菲林片拆分（任务码 dev-20261201-005）
-- 依据：sys_task dev-20261201-005 卡面；新表批准写入 scripts/model-baseline.json approvedNewTables。
-- 字符集：utf8mb4 / utf8mb4_unicode_ci；FK 默认 RESTRICT。
-- 1）print_film：菲林号（一张拼版 = 一个菲林号，含多个图案）
-- 2）print_film_pattern：菲林号-图案
-- 3）print_film_copy 加 print_film_id（所属菲林号）与 parent_film_id（拆片母片）
--    注：print_film_copy 主键本身叫 film_id（实体片ID），故所属菲林号列命名 print_film_id。
-- 4）print_film_copy_pattern：实体片实际覆盖的图案（子片用；母片未拆时为空=覆盖整张拼版）
-- 5）状态值：print_film.status = DRAFT/ISSUED/DISABLED；print_film_copy.status 新增 REMAINING（剩余可用，拆出子片后的母片）

CREATE TABLE IF NOT EXISTS print_film (
  film_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '菲林号ID（拼版）',
  film_no VARCHAR(64) NOT NULL COMMENT '菲林号（全域唯一）',
  name VARCHAR(200) NULL COMMENT '拼版名称',
  status VARCHAR(24) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/ISSUED/DISABLED',
  remark VARCHAR(500) NULL COMMENT '备注',
  lock_version INT NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
  create_by VARCHAR(64) NULL COMMENT '创建人账号',
  create_time DATETIME(3) NULL COMMENT '创建时间',
  update_by VARCHAR(64) NULL COMMENT '更新人账号',
  update_time DATETIME(3) NULL COMMENT '更新时间',
  PRIMARY KEY (film_id),
  UNIQUE KEY uk_print_film_no (film_no),
  KEY idx_print_film_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='印刷菲林号（拼版）';

CREATE TABLE IF NOT EXISTS print_film_pattern (
  film_id BIGINT NOT NULL COMMENT '菲林号ID',
  artwork_id BIGINT NOT NULL COMMENT '图案ID（print_artwork）',
  sort_no INT NOT NULL DEFAULT 0 COMMENT '拼版内顺序',
  create_by VARCHAR(64) NULL COMMENT '创建人账号',
  create_time DATETIME(3) NULL COMMENT '创建时间',
  PRIMARY KEY (film_id, artwork_id),
  KEY idx_print_film_pattern_artwork (artwork_id),
  CONSTRAINT fk_print_film_pattern_film FOREIGN KEY (film_id) REFERENCES print_film (film_id),
  CONSTRAINT fk_print_film_pattern_artwork FOREIGN KEY (artwork_id) REFERENCES print_artwork (artwork_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='菲林号-图案';

ALTER TABLE print_film_copy
  ADD COLUMN print_film_id BIGINT NULL COMMENT '所属菲林号ID（print_film）' AFTER version_id,
  ADD COLUMN parent_film_id BIGINT NULL COMMENT '拆片母片实体ID（print_film_copy.film_id）' AFTER film_request_id,
  ADD KEY idx_print_film_copy_layout (print_film_id),
  ADD KEY idx_print_film_copy_parent (parent_film_id),
  ADD CONSTRAINT fk_print_film_copy_layout FOREIGN KEY (print_film_id) REFERENCES print_film (film_id),
  ADD CONSTRAINT fk_print_film_copy_parent FOREIGN KEY (parent_film_id) REFERENCES print_film_copy (film_id);

CREATE TABLE IF NOT EXISTS print_film_copy_pattern (
  copy_id BIGINT NOT NULL COMMENT '实体片ID（print_film_copy.film_id）',
  artwork_id BIGINT NOT NULL COMMENT '该实体片覆盖的图案ID',
  create_by VARCHAR(64) NULL COMMENT '创建人账号',
  create_time DATETIME(3) NULL COMMENT '创建时间',
  PRIMARY KEY (copy_id, artwork_id),
  KEY idx_print_film_copy_pattern_artwork (artwork_id),
  CONSTRAINT fk_print_film_copy_pattern_copy FOREIGN KEY (copy_id) REFERENCES print_film_copy (film_id),
  CONSTRAINT fk_print_film_copy_pattern_artwork FOREIGN KEY (artwork_id) REFERENCES print_artwork (artwork_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='实体片-图案（拆片后生效）';

SELECT (SELECT COUNT(*) FROM print_film) AS films,
       (SELECT COUNT(*) FROM print_film_pattern) AS film_patterns,
       (SELECT COUNT(*) FROM print_film_copy_pattern) AS copy_patterns;
