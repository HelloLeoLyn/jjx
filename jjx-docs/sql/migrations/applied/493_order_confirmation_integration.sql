-- 493_order_confirmation_integration.sql
-- 任务码：dev-20261212-015（确认书流程第2卡：销售申报与审核结论接入）
-- 目的：
--   1) 订单明细保存销售的确认申报：客户版本 + 变化说明，草稿可改、提交后作为判断依据；
--   2) 登记免确认审批按钮权限 sales:order:confirmation:waive（014 只建了服务端校验，未给任何角色静默授权）。
-- 口径：
--   - 申报属于订单明细草稿字段，不是确认事实；正式结论仍只写 sales_order_confirmation（014，只增不改）。
--   - 两列均可空：历史订单不推断客户版本，缺失时由后端判定 MANUAL_REVIEW 并阻止提交审核。
--   - 菜单按 perms 判重；本迁移不向 sys_role_menu 授权，由 Owner 在用户管理里指定审批角色。
-- 幂等：是（information_schema 判列存在；sys_menu 按 perms 判重）。
-- 回滚：
--   ALTER TABLE sales_order_product DROP COLUMN customer_version, DROP COLUMN change_description;
--   DELETE FROM sys_menu WHERE perms='sales:order:confirmation:waive';
-- risk: low（仅加可空列 + 一个按钮权限，不改历史数据）。
SET NAMES utf8mb4;

DELIMITER $$
DROP PROCEDURE IF EXISTS jjx_order_confirmation_integration_493$$
CREATE PROCEDURE jjx_order_confirmation_integration_493()
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sales_order_product'
                   AND COLUMN_NAME = 'customer_version') THEN
    ALTER TABLE sales_order_product
      ADD COLUMN customer_version varchar(100) NULL COMMENT '销售申报的客户确认版本（草稿字段，非确认事实）'
      AFTER customer_material_no;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sales_order_product'
                   AND COLUMN_NAME = 'change_description') THEN
    ALTER TABLE sales_order_product
      ADD COLUMN change_description varchar(1000) NULL COMMENT '销售申报的变化说明；非空视为显式工程变化，禁止自动沿用'
      AFTER customer_version;
  END IF;
END$$
CALL jjx_order_confirmation_integration_493()$$
DROP PROCEDURE IF EXISTS jjx_order_confirmation_integration_493$$

INSERT INTO sys_menu
  (menu_name, parent_id, order_num, path, component, is_frame, is_cache, menu_type,
   visible, status, perms, icon, ancestors, requires_auth, sort, create_by, create_time,
   update_by, update_time, remark)
SELECT '批准无需确认', 16, 12, NULL, NULL, '1', '0', 'F',
       '1', '0', 'sales:order:confirmation:waive', NULL, '0,13,16', '1', 0,
       'lead', NOW(), 'lead', NOW(),
       'dev-20261212-015：订单无需确认特批，默认不授予任何角色'
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'sales:order:confirmation:waive');
