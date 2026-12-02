-- 印刷三对象模型：基础层表结构（任务码 dev-20261202-003）
-- 依据：jjx-docs/history/printing-three-object-model-dev-20261202-002.md（设计文档，Owner 已逐条确认）
-- 范围：film / style / film_style_rel / film_copy / film_copy_style + 系统级 biz_request
-- 旧表（print_artwork*、print_film*）不动、冻结只读，禁止双写；本迁移不迁移任何业务数据。

CREATE TABLE IF NOT EXISTS film (
  film_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '档案ID（叶子与组合同一张表）',
  film_no VARCHAR(64) NOT NULL COMMENT '档案编号 FL- 系列，全域唯一',
  name VARCHAR(200) NULL COMMENT '名称',
  design_file_id BIGINT NULL COMMENT '完整菲林设计图附件ID',
  design_source_json JSON NULL COMMENT '设计图来源：母图附件ID与裁剪区域',
  parent_film_id BIGINT NULL COMMENT '父档案ID（组合层级，单父）',
  status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/EXHAUSTED/DISABLED',
  lock_version INT NOT NULL DEFAULT 0 COMMENT '乐观锁',
  create_by VARCHAR(64) NULL, create_time DATETIME(3) NULL,
  update_by VARCHAR(64) NULL, update_time DATETIME(3) NULL,
  PRIMARY KEY (film_id),
  UNIQUE KEY uk_film_no (film_no),
  KEY idx_film_parent (parent_film_id),
  KEY idx_film_status (status),
  CONSTRAINT fk_film_parent FOREIGN KEY (parent_film_id) REFERENCES film (film_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='印刷菲林档案（叶子与组合）';

CREATE TABLE IF NOT EXISTS style (
  style_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '样式ID（独立对象，可多档案复用）',
  style_no VARCHAR(64) NOT NULL COMMENT '样式编号 ST- 系列，全域唯一',
  name VARCHAR(200) NULL COMMENT '样式名称',
  color_no VARCHAR(100) NULL COMMENT '色号',
  ink_no VARCHAR(200) NULL COMMENT '油墨',
  print_side VARCHAR(10) NULL COMMENT '印法（正印/反印）',
  finish VARCHAR(100) NULL COMMENT '表面效果',
  mesh INT NULL COMMENT '推荐目数',
  status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/DISABLED',
  lock_version INT NOT NULL DEFAULT 0 COMMENT '乐观锁',
  create_by VARCHAR(64) NULL, create_time DATETIME(3) NULL,
  update_by VARCHAR(64) NULL, update_time DATETIME(3) NULL,
  PRIMARY KEY (style_id),
  UNIQUE KEY uk_style_no (style_no),
  KEY idx_style_status (status),
  CONSTRAINT chk_style_mesh CHECK (mesh IS NULL OR mesh > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='印刷样式（业务数据载体）';

CREATE TABLE IF NOT EXISTS film_style_rel (
  film_id BIGINT NOT NULL COMMENT '档案ID',
  style_id BIGINT NOT NULL COMMENT '样式ID',
  create_by VARCHAR(64) NULL, create_time DATETIME(3) NULL,
  PRIMARY KEY (film_id, style_id),
  KEY idx_film_style_style (style_id),
  CONSTRAINT fk_film_style_film FOREIGN KEY (film_id) REFERENCES film (film_id),
  CONSTRAINT fk_film_style_style FOREIGN KEY (style_id) REFERENCES style (style_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='档案-样式（多对多）';

CREATE TABLE IF NOT EXISTS film_copy (
  copy_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '实体片ID',
  copy_no VARCHAR(64) NOT NULL COMMENT '实体片编号 FC- 系列，全域唯一',
  film_id BIGINT NOT NULL COMMENT '所属档案ID',
  design_file_id BIGINT NULL COMMENT '子档案设计图（拆片时裁剪或上传）',
  design_source_json JSON NULL COMMENT '设计图来源：母图附件ID与裁剪区域',
  parent_copy_id BIGINT NULL COMMENT '拆片母片ID',
  status VARCHAR(24) NOT NULL DEFAULT 'AVAILABLE' COMMENT 'AVAILABLE/REMAINING/ARCHIVED/DESTROYED',
  location VARCHAR(200) NULL COMMENT '存放位置',
  size VARCHAR(100) NULL COMMENT '尺寸',
  material VARCHAR(200) NULL COMMENT '材质',
  thickness_mm DECIMAL(10,3) NULL COMMENT '厚度(mm)',
  lock_version INT NOT NULL DEFAULT 0 COMMENT '乐观锁',
  create_by VARCHAR(64) NULL, create_time DATETIME(3) NULL,
  update_by VARCHAR(64) NULL, update_time DATETIME(3) NULL,
  PRIMARY KEY (copy_id),
  UNIQUE KEY uk_film_copy_no (copy_no),
  KEY idx_film_copy_film (film_id),
  KEY idx_film_copy_parent (parent_copy_id),
  KEY idx_film_copy_status (status),
  CONSTRAINT fk_film_copy_film FOREIGN KEY (film_id) REFERENCES film (film_id),
  CONSTRAINT fk_film_copy_parent FOREIGN KEY (parent_copy_id) REFERENCES film_copy (copy_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='印刷实体底片';

CREATE TABLE IF NOT EXISTS film_copy_style (
  copy_id BIGINT NOT NULL COMMENT '实体片ID',
  style_id BIGINT NOT NULL COMMENT '该片覆盖的样式ID',
  create_by VARCHAR(64) NULL, create_time DATETIME(3) NULL,
  PRIMARY KEY (copy_id, style_id),
  KEY idx_film_copy_style_style (style_id),
  CONSTRAINT fk_film_copy_style_copy FOREIGN KEY (copy_id) REFERENCES film_copy (copy_id),
  CONSTRAINT fk_film_copy_style_style FOREIGN KEY (style_id) REFERENCES style (style_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='实体片覆盖样式（拆片按样式）';

-- 系统级申请单：biz_type 区分业务，印刷出片 = PRINT_FILM，biz_id 指向档案
CREATE TABLE IF NOT EXISTS biz_request (
  request_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '申请单ID',
  request_no VARCHAR(64) NOT NULL COMMENT '申请单号',
  biz_type VARCHAR(40) NOT NULL COMMENT '业务类型，如 PRINT_FILM',
  biz_id BIGINT NOT NULL COMMENT '被申请对象ID',
  quantity DECIMAL(18,4) NOT NULL DEFAULT 0 COMMENT '申请数量',
  unit VARCHAR(20) NULL COMMENT '单位',
  due_date DATE NULL COMMENT '期望日期',
  status VARCHAR(24) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/PARTIAL/DONE/CANCELLED',
  remark VARCHAR(500) NULL COMMENT '说明',
  lock_version INT NOT NULL DEFAULT 0 COMMENT '乐观锁',
  create_by VARCHAR(64) NULL, create_time DATETIME(3) NULL,
  update_by VARCHAR(64) NULL, update_time DATETIME(3) NULL,
  PRIMARY KEY (request_id),
  UNIQUE KEY uk_biz_request_no (request_no),
  KEY idx_biz_request_biz (biz_type, biz_id),
  KEY idx_biz_request_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='系统级申请单（分类型）';

SELECT (SELECT COUNT(*) FROM film) films,
       (SELECT COUNT(*) FROM style) styles,
       (SELECT COUNT(*) FROM film_copy) copies,
       (SELECT COUNT(*) FROM biz_request) requests;
