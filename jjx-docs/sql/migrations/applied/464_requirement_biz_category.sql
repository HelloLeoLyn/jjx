-- 464_requirement_biz_category.sql
-- 任务码：dev-20261208-146
-- 目的：需求单增加「变更业务类型」——记录这次是哪类业务对象先变；工程资料具体改哪几项仍由处理页模块勾选，不在业务侧重复。
-- 影响：biz_requirement 加一列（可空）；字典新增 1 个类型 + 6 个条目。
-- 幂等：是（列按 information_schema 判断；字典按 dict_code/item_key 判重）。
-- 回滚：ALTER TABLE biz_requirement DROP COLUMN biz_category; 再删字典项与字典。
-- 执行：只写不执行；由用户手工全库备份后 scripts/db-migrate.sh 单跑本文件。
SET NAMES utf8mb4;

DELIMITER $$
DROP PROCEDURE IF EXISTS jjx_requirement_biz_category_464$$
CREATE PROCEDURE jjx_requirement_biz_category_464()
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='biz_requirement' AND COLUMN_NAME='biz_category') THEN
    ALTER TABLE biz_requirement
      ADD COLUMN biz_category VARCHAR(30) NULL COMMENT '变更业务类型：SPEC规格/PACKAGING包装/PRICE价格/DELIVERY交期/ENGINEERING工程资料/OTHER其他' AFTER need_resample;
  END IF;
END$$
DELIMITER ;
CALL jjx_requirement_biz_category_464();
DROP PROCEDURE jjx_requirement_biz_category_464;

INSERT INTO sys_dict (dict_code, dict_name, dict_group, remark, sort_order, is_active)
SELECT 'requirement_biz_category','变更业务类型','biz','需求单“谁先变”；工程资料具体项由处理页模块勾选',0,1
WHERE NOT EXISTS (SELECT 1 FROM sys_dict WHERE dict_code='requirement_biz_category');

INSERT INTO sys_dict_item (dict_code,item_key,item_value,label,sort_order,is_active)
SELECT 'requirement_biz_category','SPEC','SPEC','产品规格',1,1
WHERE NOT EXISTS (SELECT 1 FROM sys_dict_item WHERE dict_code='requirement_biz_category' AND item_key='SPEC');
INSERT INTO sys_dict_item (dict_code,item_key,item_value,label,sort_order,is_active)
SELECT 'requirement_biz_category','PACKAGING','PACKAGING','包装标识',2,1
WHERE NOT EXISTS (SELECT 1 FROM sys_dict_item WHERE dict_code='requirement_biz_category' AND item_key='PACKAGING');
INSERT INTO sys_dict_item (dict_code,item_key,item_value,label,sort_order,is_active)
SELECT 'requirement_biz_category','PRICE','PRICE','报价价格',3,1
WHERE NOT EXISTS (SELECT 1 FROM sys_dict_item WHERE dict_code='requirement_biz_category' AND item_key='PRICE');
INSERT INTO sys_dict_item (dict_code,item_key,item_value,label,sort_order,is_active)
SELECT 'requirement_biz_category','DELIVERY','DELIVERY','订单交期',4,1
WHERE NOT EXISTS (SELECT 1 FROM sys_dict_item WHERE dict_code='requirement_biz_category' AND item_key='DELIVERY');
INSERT INTO sys_dict_item (dict_code,item_key,item_value,label,sort_order,is_active)
SELECT 'requirement_biz_category','ENGINEERING','ENGINEERING','工程资料',5,1
WHERE NOT EXISTS (SELECT 1 FROM sys_dict_item WHERE dict_code='requirement_biz_category' AND item_key='ENGINEERING');
INSERT INTO sys_dict_item (dict_code,item_key,item_value,label,sort_order,is_active)
SELECT 'requirement_biz_category','OTHER','OTHER','其他',6,1
WHERE NOT EXISTS (SELECT 1 FROM sys_dict_item WHERE dict_code='requirement_biz_category' AND item_key='OTHER');