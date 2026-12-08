-- 462_requirement_change_fields.sql
-- 任务码：dev-20261208-111
-- 目的：变更单（业务需求单）新口径补字段。
--   1) biz_requirement 增加指派：assignee_id / assignee_name / assign_time；
--   2) biz_requirement_item 增加变更前值 old_value、替换目标 replace_target_id；
--   3) 初始化来源类型字典 requirement_source_type（product/quotation/sales_order/sample_order），
--      ext_data.picker 存前端选择器标识。
-- 口径：来源单据复用 biz_type/biz_id/biz_no，不新增 source_type/source_id/source_no；
--       是否需要打样复用 need_resample；状态 7 已生效使用现有 tinyint 列，不改列类型。
-- 影响：两张表各加列（可空，无默认值回填）；字典新增 1 个类型 + 4 个条目。
-- 幂等：是（information_schema 判列存在；字典按唯一键 upsert，重复执行不报错）。
-- 回滚：
--   ALTER TABLE biz_requirement DROP COLUMN assignee_id, DROP COLUMN assignee_name, DROP COLUMN assign_time;
--   ALTER TABLE biz_requirement_item DROP COLUMN old_value, DROP COLUMN replace_target_id;
--   DELETE FROM sys_dict_item WHERE dict_code = 'requirement_source_type';
--   DELETE FROM sys_dict WHERE dict_code = 'requirement_source_type';
-- risk: low（仅加列与字典初始化，不改历史数据）。
-- 执行：本文件只写不执行；由用户先做全库手工备份，再用
--       scripts/db-migrate.sh --file jjx-docs/sql/migrations/462_requirement_change_fields.sql
--       --yes --task dev-20261208-111 --backup <手工备份.sql> 单独执行，避免顺带执行 453/461。

SET NAMES utf8mb4;

DELIMITER $$
DROP PROCEDURE IF EXISTS jjx_requirement_change_fields_462$$
CREATE PROCEDURE jjx_requirement_change_fields_462()
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'biz_requirement' AND COLUMN_NAME = 'assignee_id') THEN
    ALTER TABLE biz_requirement
      ADD COLUMN assignee_id BIGINT NULL COMMENT '指派给用户ID' AFTER apply_time;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'biz_requirement' AND COLUMN_NAME = 'assignee_name') THEN
    ALTER TABLE biz_requirement
      ADD COLUMN assignee_name VARCHAR(50) NULL COMMENT '指派人姓名（冗余展示）' AFTER assignee_id;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'biz_requirement' AND COLUMN_NAME = 'assign_time') THEN
    ALTER TABLE biz_requirement
      ADD COLUMN assign_time DATETIME NULL COMMENT '指派时间' AFTER assignee_name;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'biz_requirement_item' AND COLUMN_NAME = 'old_value') THEN
    ALTER TABLE biz_requirement_item
      ADD COLUMN old_value VARCHAR(500) NULL COMMENT '变更前值（UPDATE/REPLACE 时记录）' AFTER field;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'biz_requirement_item' AND COLUMN_NAME = 'replace_target_id') THEN
    ALTER TABLE biz_requirement_item
      ADD COLUMN replace_target_id BIGINT NULL COMMENT '替换目标ID（action=REPLACE 时指向新对象）' AFTER target_id;
  END IF;
END$$
DELIMITER ;
CALL jjx_requirement_change_fields_462();
DROP PROCEDURE jjx_requirement_change_fields_462;

-- 来源类型字典：系统维护，ext_data.picker 为前端选择器标识
INSERT INTO sys_dict (dict_code, dict_name, dict_group, remark, sort_order, is_active, tenant_id)
VALUES ('requirement_source_type', '需求来源类型', 'biz',
        '需求单来源单据类型；ext_data.picker 为前端选择器标识', 0, 1, 1)
ON DUPLICATE KEY UPDATE
  dict_name = VALUES(dict_name),
  dict_group = VALUES(dict_group),
  remark = VALUES(remark),
  is_active = VALUES(is_active),
  update_time = NOW();

INSERT INTO sys_dict_item (dict_code, item_key, item_value, label, remark, sort_order, is_active, ext_data, tenant_id)
VALUES
  ('requirement_source_type', 'product', 'product', '产品', '来源选择产品档案', 1, 1, JSON_OBJECT('picker', 'product'), 1),
  ('requirement_source_type', 'quotation', 'quotation', '报价单', '来源选择报价单', 2, 1, JSON_OBJECT('picker', 'quotation'), 1),
  ('requirement_source_type', 'sales_order', 'sales_order', '销售订单', '来源选择销售订单', 3, 1, JSON_OBJECT('picker', 'sales_order'), 1),
  ('requirement_source_type', 'sample_order', 'sample_order', '打样单', '来源选择打样单', 4, 1, JSON_OBJECT('picker', 'sample_order'), 1)
ON DUPLICATE KEY UPDATE
  item_value = VALUES(item_value),
  label = VALUES(label),
  remark = VALUES(remark),
  sort_order = VALUES(sort_order),
  is_active = VALUES(is_active),
  ext_data = VALUES(ext_data),
  update_time = NOW();

SELECT COLUMN_NAME, COLUMN_TYPE FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'biz_requirement'
   AND COLUMN_NAME IN ('assignee_id', 'assignee_name', 'assign_time');

SELECT COLUMN_NAME, COLUMN_TYPE FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'biz_requirement_item'
   AND COLUMN_NAME IN ('old_value', 'replace_target_id');

SELECT dict_code, item_key, item_value, label, ext_data FROM sys_dict_item
 WHERE dict_code = 'requirement_source_type' AND deleted = 0 ORDER BY sort_order;
