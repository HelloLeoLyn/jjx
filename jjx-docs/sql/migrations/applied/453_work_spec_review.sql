-- 453_work_spec_review.sql
-- 任务码：dev-20261205-014
-- 目的：产品作业规范定版改两步审核（提交定版 → 待审核 → 审核通过生效，驳回回草稿）；
--       版本行记录审核人、审核时间与驳回理由，供版本列表展示与追溯。
-- 影响：product_work_spec_version 新增 reviewed_by / reviewed_at / reject_reason 三列；
--       status 增加 PENDING（待审核）、REJECTED（已驳回）两个取值，现有 varchar(20) 足够，不改列类型。
-- 口径：已发布/已停用版本不受影响；PENDING/REJECTED 版本不会被「最新已发布版本」选中，也不会被工单绑定。
-- 幂等：是（列已存在时跳过）。
-- 回滚：ALTER TABLE product_work_spec_version DROP COLUMN reviewed_by, DROP COLUMN reviewed_at, DROP COLUMN reject_reason;
SET NAMES utf8mb4;
DELIMITER $$
DROP PROCEDURE IF EXISTS jjx_work_spec_review_453$$
CREATE PROCEDURE jjx_work_spec_review_453()
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'product_work_spec_version' AND COLUMN_NAME = 'reviewed_by') THEN
    ALTER TABLE product_work_spec_version
      ADD COLUMN reviewed_by varchar(64) NULL COMMENT '审核人（审核通过或驳回时记录）' AFTER published_by;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'product_work_spec_version' AND COLUMN_NAME = 'reviewed_at') THEN
    ALTER TABLE product_work_spec_version
      ADD COLUMN reviewed_at datetime NULL COMMENT '审核时间（通过或驳回）' AFTER reviewed_by;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'product_work_spec_version' AND COLUMN_NAME = 'reject_reason') THEN
    ALTER TABLE product_work_spec_version
      ADD COLUMN reject_reason varchar(500) NULL COMMENT '驳回理由（仅 REJECTED 版本有值）' AFTER reviewed_at;
  END IF;
END$$
DELIMITER ;
CALL jjx_work_spec_review_453();
DROP PROCEDURE jjx_work_spec_review_453;

SELECT COLUMN_NAME, COLUMN_TYPE FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'product_work_spec_version'
   AND COLUMN_NAME IN ('reviewed_by','reviewed_at','reject_reason');
