-- 468_requirement_product_id.sql
-- 任务码：dev-20261209-004
-- 目的：变更单能回答“改的是哪个产品”——biz_requirement 增加 product_id，并建索引。
-- 口径：产品只存 product_id 一处，不新增 product_code/product_name 冗余列；
--       建单时按来源单解析（product 直接取 biz_id；sample_order 取打样单 product_id；
--       sales_order/quotation 取明细，唯一才取，多个留空），解析不到不阻断建单；
--       处理页可手动选产品并落 product_id。
-- 影响：仅加一列 + 一个普通索引，可空、无历史数据回填。
-- 幂等：是（information_schema 判列/索引存在，重复执行不报错）。
-- 回滚：
--   ALTER TABLE biz_requirement DROP INDEX idx_biz_requirement_product_id;
--   ALTER TABLE biz_requirement DROP COLUMN product_id;
-- risk: low（仅加列与索引）。
-- 执行：本文件只写不执行；由用户先做全库手工备份，再用
--       scripts/db-migrate.sh --file jjx-docs/sql/migrations/468_requirement_product_id.sql
--       --yes --task dev-20261209-004 --backup <手工备份.sql> 单独执行，避免顺带执行 453/461。

SET NAMES utf8mb4;

DELIMITER $$
DROP PROCEDURE IF EXISTS jjx_requirement_product_id_468$$
CREATE PROCEDURE jjx_requirement_product_id_468()
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'biz_requirement' AND COLUMN_NAME = 'product_id') THEN
    ALTER TABLE biz_requirement
      ADD COLUMN product_id BIGINT NULL COMMENT '产品ID（来源单解析或处理页选择）' AFTER biz_no;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.STATISTICS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'biz_requirement'
                   AND INDEX_NAME = 'idx_biz_requirement_product_id') THEN
    ALTER TABLE biz_requirement
      ADD INDEX idx_biz_requirement_product_id (product_id);
  END IF;
END$$
DELIMITER ;
CALL jjx_requirement_product_id_468();
DROP PROCEDURE jjx_requirement_product_id_468;

SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_COMMENT
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'biz_requirement' AND COLUMN_NAME = 'product_id';

SELECT INDEX_NAME, COLUMN_NAME, NON_UNIQUE
  FROM information_schema.STATISTICS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'biz_requirement'
   AND INDEX_NAME = 'idx_biz_requirement_product_id';
