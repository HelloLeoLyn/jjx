-- MySQL dump 10.13  Distrib 8.4.10, for Linux (x86_64)
--
-- Host: 127.0.0.1    Database: jjx_erp_db
-- ------------------------------------------------------
-- Server version	8.4.10-0ubuntu0.26.04.1

/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
/*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
/*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
/*!50503 SET NAMES utf8mb4 */;
/*!40103 SET @OLD_TIME_ZONE=@@TIME_ZONE */;
/*!40103 SET TIME_ZONE='+00:00' */;
/*!40014 SET @OLD_UNIQUE_CHECKS=@@UNIQUE_CHECKS, UNIQUE_CHECKS=0 */;
/*!40014 SET @OLD_FOREIGN_KEY_CHECKS=@@FOREIGN_KEY_CHECKS, FOREIGN_KEY_CHECKS=0 */;
/*!40101 SET @OLD_SQL_MODE=@@SQL_MODE, SQL_MODE='NO_AUTO_VALUE_ON_ZERO' */;
/*!40111 SET @OLD_SQL_NOTES=@@SQL_NOTES, SQL_NOTES=0 */;

--
-- Table structure for table `print_artwork`
--

DROP TABLE IF EXISTS `print_artwork`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
  KEY `fk_print_artwork_default_version` (`default_version_id`,`artwork_id`),
  CONSTRAINT `fk_print_artwork_default_version` FOREIGN KEY (`default_version_id`, `artwork_id`) REFERENCES `print_artwork_version` (`version_id`, `artwork_id`)
) ENGINE=InnoDB AUTO_INCREMENT=8 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='印刷图案主档';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `print_artwork_version`
--

DROP TABLE IF EXISTS `print_artwork_version`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
  KEY `idx_print_artwork_version_status` (`artwork_id`,`status`),
  CONSTRAINT `fk_print_artwork_version_artwork` FOREIGN KEY (`artwork_id`) REFERENCES `print_artwork` (`artwork_id`)
) ENGINE=InnoDB AUTO_INCREMENT=8 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='印刷图案版本';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `print_film_copy`
--

DROP TABLE IF EXISTS `print_film_copy`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `print_film_copy` (
  `film_id` bigint NOT NULL AUTO_INCREMENT COMMENT '实体底片ID',
  `film_no` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '底片编号（实体唯一）',
  `version_id` bigint NOT NULL COMMENT '图案版本ID',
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
  PRIMARY KEY (`film_id`),
  UNIQUE KEY `uk_print_film_copy_no` (`film_no`),
  UNIQUE KEY `uk_print_film_copy_version` (`version_id`,`film_id`),
  KEY `idx_print_film_copy_status` (`version_id`,`status`),
  KEY `fk_print_film_copy_request` (`film_request_id`,`version_id`),
  CONSTRAINT `fk_print_film_copy_request` FOREIGN KEY (`film_request_id`, `version_id`) REFERENCES `print_film_request` (`request_id`, `version_id`),
  CONSTRAINT `fk_print_film_copy_version` FOREIGN KEY (`version_id`) REFERENCES `print_artwork_version` (`version_id`),
  CONSTRAINT `chk_print_film_copy_thickness` CHECK ((`thickness_mm` > 0))
) ENGINE=InnoDB AUTO_INCREMENT=4 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='印刷实体底片';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `print_film_request`
--

DROP TABLE IF EXISTS `print_film_request`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `print_film_request` (
  `request_id` bigint NOT NULL AUTO_INCREMENT COMMENT '出片申请ID',
  `request_no` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '出片申请编号',
  `version_id` bigint NOT NULL COMMENT '所属菲林版本',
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
  CONSTRAINT `fk_print_film_request_version` FOREIGN KEY (`version_id`) REFERENCES `print_artwork_version` (`version_id`),
  CONSTRAINT `chk_print_film_request_qty` CHECK ((`requested_quantity` between 1 and 500)),
  CONSTRAINT `chk_print_film_request_thickness` CHECK ((`thickness_mm` > 0))
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='菲林出片申请（回片数量与进度由关联实物派生）';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `print_frame_stretch`
--

DROP TABLE IF EXISTS `print_frame_stretch`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `print_frame_stretch` (
  `stretch_id` bigint NOT NULL AUTO_INCREMENT COMMENT '绷网履历ID',
  `frame_id` bigint NOT NULL COMMENT '网框ID（engineering_screen_frame）',
  `mesh` int NOT NULL COMMENT '目数',
  `tension_n_cm` decimal(8,2) NOT NULL COMMENT '张力(N/cm)',
  `material` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '网纱材料',
  `stretch_time` datetime(3) NOT NULL COMMENT '绷网时间',
  `qualified` tinyint(1) NOT NULL DEFAULT '0' COMMENT '是否合格',
  `end_time` datetime(3) DEFAULT NULL COMMENT '结束时间（NULL=当前开放段）',
  `open_frame_id` bigint GENERATED ALWAYS AS ((case when (`end_time` is null) then `frame_id` else NULL end)) STORED COMMENT '开放段唯一键',
  `lock_version` int NOT NULL DEFAULT '0' COMMENT '乐观锁版本',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '创建人账号',
  `create_time` datetime(3) DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '更新人账号',
  `update_time` datetime(3) DEFAULT NULL COMMENT '更新时间',
  `stretch_no` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`stretch_id`),
  UNIQUE KEY `uk_print_frame_stretch_id` (`frame_id`,`stretch_id`),
  UNIQUE KEY `uk_print_frame_stretch_open` (`open_frame_id`),
  UNIQUE KEY `uk_print_stretch_no` (`stretch_no`),
  KEY `idx_print_frame_stretch_frame` (`frame_id`,`stretch_time`),
  CONSTRAINT `fk_print_frame_stretch_frame` FOREIGN KEY (`frame_id`) REFERENCES `engineering_screen_frame` (`frame_id`),
  CONSTRAINT `chk_print_frame_stretch_mesh` CHECK ((`mesh` > 0)),
  CONSTRAINT `chk_print_frame_stretch_tension` CHECK ((`tension_n_cm` > 0))
) ENGINE=InnoDB AUTO_INCREMENT=2 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='网框绷网履历';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `print_kit_shortage`
--

DROP TABLE IF EXISTS `print_kit_shortage`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `print_kit_shortage` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `scope` varchar(10) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'ORDER 工单 / PRODUCT 产品预检',
  `order_id` bigint NOT NULL DEFAULT '0',
  `order_no` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `product_id` bigint NOT NULL DEFAULT '0',
  `routing_item_id` bigint NOT NULL DEFAULT '0',
  `process_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `resource_type` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'MATERIAL / SCREEN_PLATE / DIE / DOC',
  `resource_key` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '资源标识（物料ID/版本ID…）',
  `resource_code` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `resource_name` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `need_qty` decimal(18,4) NOT NULL DEFAULT '0.0000',
  `available_qty` decimal(18,4) NOT NULL DEFAULT '0.0000',
  `gap_qty` decimal(18,4) NOT NULL DEFAULT '0.0000',
  `unit` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `status` tinyint NOT NULL DEFAULT '0' COMMENT '0 待处理 / 1 已关闭',
  `owner` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `first_found_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `last_check_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `last_notified_at` datetime(3) DEFAULT NULL,
  `closed_reason` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `closed_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `closed_at` datetime(3) DEFAULT NULL,
  `active_marker` tinyint GENERATED ALWAYS AS (if((`status` = 0),1,NULL)) STORED,
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `create_time` datetime(3) DEFAULT NULL,
  `update_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `update_time` datetime(3) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_print_kit_active` (`scope`,`product_id`,`order_id`,`routing_item_id`,`resource_type`,`resource_key`,`active_marker`),
  KEY `idx_print_kit_status` (`status`,`last_check_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='印刷多资源齐套缺口';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `print_use_segment`
--

DROP TABLE IF EXISTS `print_use_segment`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `print_use_segment` (
  `segment_id` bigint NOT NULL AUTO_INCREMENT COMMENT '用版分段ID',
  `execution_id` bigint NOT NULL COMMENT '生产执行ID',
  `spec_version_id` bigint NOT NULL COMMENT '规范版本ID',
  `routing_item_id` bigint NOT NULL COMMENT '路线行ID',
  `version_id` bigint NOT NULL COMMENT '图案版本ID',
  `plate_id` bigint NOT NULL COMMENT '网版ID（engineering_screen_plate）',
  `start_time` datetime(3) NOT NULL COMMENT '开始时间',
  `end_time` datetime(3) DEFAULT NULL COMMENT '结束时间（NULL=开放段）',
  `operator_id` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '操作人账号',
  `operator_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '操作人显示名',
  `reason` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '换版原因',
  `request_id` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '幂等请求号',
  `snapshot` json DEFAULT NULL COMMENT '当时显示快照',
  `open_execution_id` bigint GENERATED ALWAYS AS ((case when (`end_time` is null) then `execution_id` else NULL end)) STORED COMMENT '执行开放段唯一键',
  `open_plate_id` bigint GENERATED ALWAYS AS ((case when (`end_time` is null) then `plate_id` else NULL end)) STORED COMMENT '网版开放段唯一键',
  `lock_version` int NOT NULL DEFAULT '0' COMMENT '乐观锁版本',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '创建人账号',
  `create_time` datetime(3) DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '更新人账号',
  `update_time` datetime(3) DEFAULT NULL COMMENT '更新时间',
  PRIMARY KEY (`segment_id`),
  UNIQUE KEY `uk_print_use_segment_request` (`request_id`),
  UNIQUE KEY `uk_print_use_segment_exec_open` (`open_execution_id`),
  UNIQUE KEY `uk_print_use_segment_plate_open` (`open_plate_id`),
  KEY `idx_print_use_segment_exec_time` (`execution_id`,`start_time`),
  KEY `idx_print_use_segment_version_end` (`version_id`,`end_time`),
  KEY `fk_print_use_segment_plate` (`plate_id`),
  CONSTRAINT `fk_print_use_segment_plate` FOREIGN KEY (`plate_id`) REFERENCES `engineering_screen_plate` (`plate_id`),
  CONSTRAINT `fk_print_use_segment_version` FOREIGN KEY (`version_id`) REFERENCES `print_artwork_version` (`version_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='生产实际用版分段';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

-- Dump completed on 2026-11-30 19:31:27
