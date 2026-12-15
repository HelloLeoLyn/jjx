-- 514_approve_async_outbox.sql
-- dev-20261215-003：审核后处理异步化与联动职责拆分。
-- 1) 新增 sys_event_outbox：审核/回签事务内持久化事件，独立 worker 重试、可查状态。
-- 2) 样品单增加来源明细唯一键字段，去掉审核后创建打样对来源订单 FOR UPDATE 锁后的防重兜底。
-- 3) 通知/任务增加异步投递去重键，同一 outbox 事件重试不重复创建。
-- risk: low（新建表 + 加可空列/索引；不改历史业务数据）
--
-- 回滚：
--   DROP TABLE IF EXISTS sys_event_outbox;
--   ALTER TABLE sales_sample_order DROP INDEX uk_sample_order_active_source,
--     DROP COLUMN active_source_key, DROP COLUMN source_item_id;
--   ALTER TABLE sys_notification DROP INDEX uk_notification_dedupe, DROP COLUMN dedupe_key;
--   ALTER TABLE sys_task DROP INDEX uk_task_dedupe, DROP COLUMN dedupe_key;

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS sys_event_outbox (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '事件ID',
  event_code VARCHAR(80) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '事件编码，order.approved/order.confirmed 或内部后处理步骤',
  biz_type VARCHAR(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '业务类型，订单为 order',
  biz_id BIGINT NULL COMMENT '业务ID（订单ID）',
  biz_no VARCHAR(80) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL COMMENT '业务单号',
  payload JSON NOT NULL COMMENT '事件载荷快照',
  dedupe_key VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL COMMENT '合并/幂等键',
  status TINYINT NOT NULL DEFAULT 0 COMMENT '0待处理 1处理中 2成功 3失败',
  retry_count INT NOT NULL DEFAULT 0 COMMENT '已重试次数',
  max_retry INT NOT NULL DEFAULT 5 COMMENT '最大重试次数',
  next_retry_time DATETIME NULL COMMENT '下次可处理时间',
  lock_time DATETIME NULL COMMENT '处理中抢占时间（超时回收）',
  finished_time DATETIME NULL COMMENT '完成时间',
  last_error VARCHAR(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL COMMENT '最近失败原因',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  active_key VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci
    GENERATED ALWAYS AS (CASE WHEN status IN (0,1) THEN dedupe_key ELSE NULL END) STORED
    COMMENT '待处理/处理中去重键，成功后释放允许再次入队',
  PRIMARY KEY (id),
  UNIQUE KEY uk_event_outbox_active (active_key),
  KEY idx_event_outbox_status_time (status, next_retry_time),
  KEY idx_event_outbox_biz (biz_type, biz_id, id),
  KEY idx_event_outbox_event_status (event_code, status, next_retry_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='审核后处理异步事件 outbox（dev-20261215-003）';

DELIMITER $$
DROP PROCEDURE IF EXISTS jjx_sample_order_source_item_514$$
CREATE PROCEDURE jjx_sample_order_source_item_514()
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='sales_sample_order' AND COLUMN_NAME='source_item_id') THEN
    ALTER TABLE sales_sample_order
      ADD COLUMN source_item_id BIGINT NULL COMMENT '来源销售订单明细ID（SALES_ORDER 来源幂等防重）' AFTER source_no;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='sales_sample_order' AND COLUMN_NAME='active_source_key') THEN
    ALTER TABLE sales_sample_order
      ADD COLUMN active_source_key VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci
        GENERATED ALWAYS AS (
          CASE WHEN deleted=0 AND source_type='SALES_ORDER' AND source_item_id IS NOT NULL
                    AND sample_status IN (1,2,3,4,5,6,7,9)
               THEN CONCAT(source_no, ':', source_item_id)
               ELSE NULL END
        ) STORED COMMENT 'SALES_ORDER 来源明细有效样品唯一键';
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.STATISTICS
                 WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='sales_sample_order'
                   AND INDEX_NAME='uk_sample_order_active_source') THEN
    ALTER TABLE sales_sample_order ADD UNIQUE KEY uk_sample_order_active_source (active_source_key);
  END IF;
END$$
CALL jjx_sample_order_source_item_514()$$
DROP PROCEDURE IF EXISTS jjx_sample_order_source_item_514$$
DELIMITER ;


DELIMITER $$
DROP PROCEDURE IF EXISTS jjx_async_dedupe_514$$
CREATE PROCEDURE jjx_async_dedupe_514()
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='sys_notification' AND COLUMN_NAME='dedupe_key') THEN
    ALTER TABLE sys_notification
      ADD COLUMN dedupe_key VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL
        COMMENT '异步事件投递去重键（dev-20261215-003）' AFTER event_code;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.STATISTICS
                 WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='sys_notification' AND INDEX_NAME='uk_notification_dedupe') THEN
    ALTER TABLE sys_notification ADD UNIQUE KEY uk_notification_dedupe (dedupe_key);
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='sys_task' AND COLUMN_NAME='dedupe_key') THEN
    ALTER TABLE sys_task
      ADD COLUMN dedupe_key VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL
        COMMENT '异步事件投递去重键（dev-20261215-003）' AFTER source_event;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.STATISTICS
                 WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='sys_task' AND INDEX_NAME='uk_task_dedupe') THEN
    ALTER TABLE sys_task ADD UNIQUE KEY uk_task_dedupe (dedupe_key);
  END IF;
END$$
CALL jjx_async_dedupe_514()$$
DROP PROCEDURE IF EXISTS jjx_async_dedupe_514$$
DELIMITER ;

