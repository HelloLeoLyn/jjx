-- dev-20261202-011: historical schema-only test fixture, captured before migration430.
-- No business data; no target schema reference; all tables live only in random isolated test schema.

CREATE TABLE `print_artwork` (
  `artwork_id` bigint NOT NULL AUTO_INCREMENT COMMENT '图案主档ID',
  `artwork_no` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '图案编号（全域唯一）',
  `name` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '图案名称',
  `purpose` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '用途',
  `family` varchar(24) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '面板/上线/下线',
  `set_code` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '编组标签（仅分组，无整套版本）',
  `sample_order_id` bigint DEFAULT NULL COMMENT '来源打样单ID',
  `default_version_id` bigint DEFAULT NULL COMMENT '默认版本ID（仅工程建议）',
  `lock_version` int NOT NULL DEFAULT '0' COMMENT '乐观锁版本',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '创建人账号',
  `create_time` datetime(3) DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '更新人账号',
  `update_time` datetime(3) DEFAULT NULL COMMENT '更新时间',
  `number_series` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`artwork_id`),
  UNIQUE KEY `uk_print_artwork_no` (`artwork_no`),
  KEY `idx_print_artwork_set_family` (`set_code`,`family`),
  KEY `idx_print_artwork_name` (`name`),
  KEY `fk_print_artwork_default_version` (`default_version_id`,`artwork_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='印刷图案主档';

CREATE TABLE `print_artwork_version` (
  `version_id` bigint NOT NULL AUTO_INCREMENT COMMENT '图案版本ID',
  `artwork_id` bigint NOT NULL COMMENT '图案ID',
  `version_no` varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '版本号（图案内唯一）',
  `status` varchar(24) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'DRAFT/REVIEW/APPROVED/RELEASED/DISABLED',
  `drawing_file_id` bigint DEFAULT NULL COMMENT '图纸附件ID（sys_attachment_ref 钉住）',
  `technical_spec` text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '技术要求',
  `designer_id` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '设计人账号',
  `approved_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '批准人',
  `approved_time` datetime(3) DEFAULT NULL COMMENT '批准时间',
  `released_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '发布人',
  `released_time` datetime(3) DEFAULT NULL COMMENT '发布时间',
  `lock_version` int NOT NULL DEFAULT '0' COMMENT '乐观锁版本',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '创建人账号',
  `create_time` datetime(3) DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '更新人账号',
  `update_time` datetime(3) DEFAULT NULL COMMENT '更新时间',
  `styles_json` json DEFAULT NULL,
  PRIMARY KEY (`version_id`),
  UNIQUE KEY `uk_print_artwork_version_no` (`artwork_id`,`version_no`),
  UNIQUE KEY `uk_print_artwork_version_id` (`version_id`,`artwork_id`),
  KEY `idx_print_artwork_version_status` (`artwork_id`,`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='印刷图案版本';

CREATE TABLE `print_style` (
  `style_id` bigint NOT NULL AUTO_INCREMENT,
  `style_no` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '样式号，全局唯一',
  `version_id` bigint NOT NULL COMMENT '所属图案版本',
  `artwork_id` bigint NOT NULL COMMENT '所属图案',
  `product_id` bigint DEFAULT NULL COMMENT '所属产品；图案只挂一个产品时回填，其余留空',
  `name` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '样式名称',
  `print_side` varchar(10) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '正印/反印',
  `color_no` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '油墨色号',
  `ink_no` varchar(300) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '默认油墨（文字快照，不随物料改名重算）',
  `ink_material_id` bigint DEFAULT NULL COMMENT '默认油墨物料',
  `finish` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '覆膜/表面效果',
  `mesh` int DEFAULT NULL COMMENT '推荐目数',
  `status` tinyint NOT NULL DEFAULT '1' COMMENT '1启用 0停用',
  `revision` int NOT NULL DEFAULT '0',
  `remark` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `create_time` datetime(3) DEFAULT CURRENT_TIMESTAMP(3),
  `update_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `update_time` datetime(3) DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`style_id`),
  UNIQUE KEY `uk_print_style_no` (`style_no`),
  KEY `idx_print_style_version` (`version_id`),
  KEY `idx_print_style_artwork` (`artwork_id`),
  KEY `idx_print_style_product` (`product_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='菲林样式（按图案版本独立存储）';

CREATE TABLE `print_film` (
  `film_id` bigint NOT NULL AUTO_INCREMENT COMMENT '菲林号ID（拼版）',
  `film_no` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '菲林号（全域唯一）',
  `name` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '拼版名称',
  `status` varchar(24) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/ISSUED/DISABLED',
  `remark` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '备注',
  `lock_version` int NOT NULL DEFAULT '0' COMMENT '乐观锁版本',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '创建人账号',
  `create_time` datetime(3) DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '更新人账号',
  `update_time` datetime(3) DEFAULT NULL COMMENT '更新时间',
  PRIMARY KEY (`film_id`),
  UNIQUE KEY `uk_print_film_no` (`film_no`),
  KEY `idx_print_film_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='印刷菲林号（拼版）';

CREATE TABLE `print_film_pattern` (
  `film_id` bigint NOT NULL COMMENT '菲林号ID',
  `artwork_id` bigint NOT NULL COMMENT '图案ID（print_artwork）',
  `sort_no` int NOT NULL DEFAULT '0' COMMENT '拼版内顺序',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '创建人账号',
  `create_time` datetime(3) DEFAULT NULL COMMENT '创建时间',
  PRIMARY KEY (`film_id`,`artwork_id`),
  KEY `idx_print_film_pattern_artwork` (`artwork_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='菲林号-图案';

CREATE TABLE `print_film_copy` (
  `film_id` bigint NOT NULL AUTO_INCREMENT COMMENT '实体底片ID',
  `film_no` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '底片编号（实体唯一）',
  `print_film_id` bigint DEFAULT NULL COMMENT '所属菲林号ID（print_film）',
  `location` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '存放位置',
  `status` varchar(24) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'AVAILABLE/ARCHIVED/DESTROYED',
  `material` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '片基材料',
  `thickness_mm` decimal(10,3) NOT NULL COMMENT '厚度(mm)',
  `size` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '尺寸',
  `output_time` datetime(3) DEFAULT NULL COMMENT '输出时间',
  `destroy_time` datetime(3) DEFAULT NULL COMMENT '销毁时间',
  `lock_version` int NOT NULL DEFAULT '0' COMMENT '乐观锁版本',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '创建人账号',
  `create_time` datetime(3) DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '更新人账号',
  `update_time` datetime(3) DEFAULT NULL COMMENT '更新时间',
  `film_request_id` bigint DEFAULT NULL COMMENT '来源出片申请，历史实物可为空',
  `parent_film_id` bigint DEFAULT NULL COMMENT '拆片母片实体ID（print_film_copy.film_id）',
  PRIMARY KEY (`film_id`),
  UNIQUE KEY `uk_print_film_copy_no` (`film_no`),
  KEY `idx_print_film_copy_layout` (`print_film_id`),
  KEY `idx_print_film_copy_parent` (`parent_film_id`),
  KEY `idx_print_film_copy_status` (`status`),
  KEY `fk_print_film_copy_request` (`film_request_id`),
  CONSTRAINT `chk_print_film_copy_thickness` CHECK ((`thickness_mm` > 0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='印刷实体底片';

CREATE TABLE `print_film_copy_pattern` (
  `copy_id` bigint NOT NULL COMMENT '实体片ID（print_film_copy.film_id）',
  `artwork_id` bigint NOT NULL COMMENT '该实体片覆盖的图案ID',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '创建人账号',
  `create_time` datetime(3) DEFAULT NULL COMMENT '创建时间',
  PRIMARY KEY (`copy_id`,`artwork_id`),
  KEY `idx_print_film_copy_pattern_artwork` (`artwork_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='实体片-图案（拆片后生效）';

CREATE TABLE `print_film_request` (
  `request_id` bigint NOT NULL AUTO_INCREMENT COMMENT '出片申请ID',
  `request_no` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '出片申请编号',
  `version_id` bigint DEFAULT NULL COMMENT '图案版本ID（历史兼容；按菲林号出片后不再写入）',
  `film_id` bigint NOT NULL COMMENT '拼版菲林号ID（print_film），出片主体',
  `requested_quantity` int NOT NULL COMMENT '原申请张数，不随回片改写',
  `material` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '片基材质',
  `thickness_mm` decimal(10,3) NOT NULL COMMENT '厚度mm',
  `size` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '尺寸',
  `due_date` date NOT NULL COMMENT '期望回片日期',
  `remark` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '申请说明',
  `lock_version` int NOT NULL DEFAULT '0' COMMENT '并发版本号',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
  `create_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`request_id`),
  UNIQUE KEY `uk_print_film_request_no` (`request_no`),
  UNIQUE KEY `uk_print_film_request_version` (`request_id`,`version_id`),
  KEY `idx_print_film_request_version` (`version_id`,`request_id`),
  KEY `idx_print_film_request_film` (`film_id`),
  CONSTRAINT `chk_print_film_request_qty` CHECK ((`requested_quantity` between 1 and 500)),
  CONSTRAINT `chk_print_film_request_thickness` CHECK ((`thickness_mm` > 0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='菲林出片申请（回片数量与进度由关联实物派生）';

ALTER TABLE `print_artwork` ADD CONSTRAINT `fk_print_artwork_default_version` FOREIGN KEY (`default_version_id`, `artwork_id`) REFERENCES `print_artwork_version` (`version_id`, `artwork_id`);

ALTER TABLE `print_artwork_version` ADD CONSTRAINT `fk_print_artwork_version_artwork` FOREIGN KEY (`artwork_id`) REFERENCES `print_artwork` (`artwork_id`);

ALTER TABLE `print_film_pattern` ADD CONSTRAINT `fk_print_film_pattern_artwork` FOREIGN KEY (`artwork_id`) REFERENCES `print_artwork` (`artwork_id`);

ALTER TABLE `print_film_pattern` ADD CONSTRAINT `fk_print_film_pattern_film` FOREIGN KEY (`film_id`) REFERENCES `print_film` (`film_id`);

ALTER TABLE `print_film_copy` ADD CONSTRAINT `fk_print_film_copy_layout` FOREIGN KEY (`print_film_id`) REFERENCES `print_film` (`film_id`);

ALTER TABLE `print_film_copy` ADD CONSTRAINT `fk_print_film_copy_parent` FOREIGN KEY (`parent_film_id`) REFERENCES `print_film_copy` (`film_id`);

ALTER TABLE `print_film_copy` ADD CONSTRAINT `fk_print_film_copy_request` FOREIGN KEY (`film_request_id`) REFERENCES `print_film_request` (`request_id`);

ALTER TABLE `print_film_copy_pattern` ADD CONSTRAINT `fk_print_film_copy_pattern_artwork` FOREIGN KEY (`artwork_id`) REFERENCES `print_artwork` (`artwork_id`);

ALTER TABLE `print_film_copy_pattern` ADD CONSTRAINT `fk_print_film_copy_pattern_copy` FOREIGN KEY (`copy_id`) REFERENCES `print_film_copy` (`film_id`);

ALTER TABLE `print_film_request` ADD CONSTRAINT `fk_print_film_request_film` FOREIGN KEY (`film_id`) REFERENCES `print_film` (`film_id`);

ALTER TABLE `print_film_request` ADD CONSTRAINT `fk_print_film_request_version` FOREIGN KEY (`version_id`) REFERENCES `print_artwork_version` (`version_id`);

ALTER TABLE `engineering_screen_plate` ADD CONSTRAINT `fk_screen_plate_copy` FOREIGN KEY (`film_copy_id`) REFERENCES `print_film_copy` (`film_id`);

ALTER TABLE `engineering_screen_plate_pattern` ADD CONSTRAINT `fk_screen_plate_pattern_artwork` FOREIGN KEY (`artwork_id`) REFERENCES `print_artwork` (`artwork_id`);

ALTER TABLE `print_use_segment` ADD CONSTRAINT `fk_print_use_segment_version` FOREIGN KEY (`version_id`) REFERENCES `print_artwork_version` (`version_id`);
