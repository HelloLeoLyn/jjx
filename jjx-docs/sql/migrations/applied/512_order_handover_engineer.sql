-- dev-20261214-004：订单交接确认选择工程承接人，审核通过派发任务时优先使用。
-- 仅加可空列，不改 need_sample/历史数据；回滚：ALTER TABLE sales_order_product DROP COLUMN engineer_id, DROP COLUMN engineer_name;
SET NAMES utf8mb4;

DELIMITER $$
DROP PROCEDURE IF EXISTS jjx_order_handover_engineer_512$$
CREATE PROCEDURE jjx_order_handover_engineer_512()
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='sales_order_product' AND COLUMN_NAME='engineer_id') THEN
    ALTER TABLE sales_order_product ADD COLUMN engineer_id BIGINT NULL COMMENT '交接确认选择的工程承接人' AFTER need_sample;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='sales_order_product' AND COLUMN_NAME='engineer_name') THEN
    ALTER TABLE sales_order_product ADD COLUMN engineer_name VARCHAR(64) NULL COMMENT '工程承接人姓名快照' AFTER engineer_id;
  END IF;
END$$
CALL jjx_order_handover_engineer_512()$$
DROP PROCEDURE IF EXISTS jjx_order_handover_engineer_512$$
