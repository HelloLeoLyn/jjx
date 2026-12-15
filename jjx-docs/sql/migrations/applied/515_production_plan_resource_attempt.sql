-- 515_production_plan_resource_attempt.sql
-- dev-20261215-004：生产计划生成动作统一尝试本单齐套/成品预留/原料占用，记录失败供列表重试。
-- 仅在 production_order（PLAN 行）增加可空结果字段；不改历史数据、不新增表。
-- risk: low（加可空列）
--
-- 回滚：
--   ALTER TABLE production_order
--     DROP COLUMN kit_shortage_count,
--     DROP COLUMN kit_check_error,
--     DROP COLUMN stock_reserve_error,
--     DROP COLUMN material_reserve_error,
--     DROP COLUMN resource_attempt_time;

SET NAMES utf8mb4;

DELIMITER $$
DROP PROCEDURE IF EXISTS jjx_plan_resource_attempt_515$$
CREATE PROCEDURE jjx_plan_resource_attempt_515()
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='production_order' AND COLUMN_NAME='kit_shortage_count') THEN
    ALTER TABLE production_order
      ADD COLUMN kit_shortage_count INT NULL COMMENT '生成/重试计划时本单齐套缺料种数；NULL=未检查' AFTER work_spec_version_id;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='production_order' AND COLUMN_NAME='kit_check_error') THEN
    ALTER TABLE production_order
      ADD COLUMN kit_check_error VARCHAR(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL
        COMMENT '本单齐套检查失败原因（成功为空）' AFTER kit_shortage_count;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='production_order' AND COLUMN_NAME='stock_reserve_error') THEN
    ALTER TABLE production_order
      ADD COLUMN stock_reserve_error VARCHAR(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL
        COMMENT '成品预留失败原因（成功为空）' AFTER kit_check_error;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='production_order' AND COLUMN_NAME='material_reserve_error') THEN
    ALTER TABLE production_order
      ADD COLUMN material_reserve_error VARCHAR(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL
        COMMENT '原料占用失败原因（成功为空）' AFTER stock_reserve_error;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='production_order' AND COLUMN_NAME='resource_attempt_time') THEN
    ALTER TABLE production_order
      ADD COLUMN resource_attempt_time DATETIME NULL COMMENT '最近一次计划资源占用/检查尝试时间' AFTER material_reserve_error;
  END IF;
END$$
CALL jjx_plan_resource_attempt_515()$$
DROP PROCEDURE IF EXISTS jjx_plan_resource_attempt_515$$
DELIMITER ;
