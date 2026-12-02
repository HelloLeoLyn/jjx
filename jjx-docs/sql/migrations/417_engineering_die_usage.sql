-- 417_engineering_die_usage.sql
-- dev-20261202-008：刀模使用记录（领用/归还）。提案：jjx-docs/history/die-usage-ledger-design-dev-20261202-008.md
-- 口径：一条记录一次领用；归还写同一行（RETURNED），不删除历史；在借= status='BORROWED'。
CREATE TABLE IF NOT EXISTS `engineering_die_usage` (
  `usage_id` bigint NOT NULL AUTO_INCREMENT COMMENT '使用记录ID',
  `die_id` bigint NOT NULL COMMENT '刀模ID（engineering_die.die_id）',
  `borrower` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '领用人',
  `borrow_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '领用时间',
  `due_date` date DEFAULT NULL COMMENT '预计归还日期',
  `return_time` datetime DEFAULT NULL COMMENT '归还时间',
  `returner` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '归还登记人',
  `quantity` int NOT NULL DEFAULT '1' COMMENT '领用把数',
  `order_no` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '关联工单/机台',
  `remark` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '备注',
  `status` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'BORROWED' COMMENT 'BORROWED在借/RETURNED已归还',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '创建人',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '更新人',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`usage_id`),
  KEY `idx_engineering_die_usage_die_status` (`die_id`,`status`),
  KEY `idx_engineering_die_usage_status` (`status`),
  CONSTRAINT `fk_engineering_die_usage_die` FOREIGN KEY (`die_id`) REFERENCES `engineering_die` (`die_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='工程-刀模使用记录（领用/归还）';
