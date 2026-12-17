-- dev-20261217-014：客户回签确认方式字典（值即中文，回签弹窗与确认书打印页共用）。
-- 仅字典种子，幂等可重跑；按 db-migrate.sh 执行。
SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

INSERT INTO sys_dict (dict_code,dict_name,dict_group,remark,sort_order,is_active,deleted,tenant_id)
SELECT 'sales_confirm_method','客户确认方式','sales','客户回签「确认方式」下拉（值即中文，直接落库/打印）',101,1,0,1
WHERE NOT EXISTS (SELECT 1 FROM sys_dict WHERE dict_code='sales_confirm_method' AND tenant_id=1 AND deleted=0);

INSERT INTO sys_dict_item (dict_code,item_key,item_value,label,sort_order,is_active,deleted,tenant_id)
SELECT 'sales_confirm_method','sign','签字回传','签字回传',1,1,0,1
WHERE NOT EXISTS (SELECT 1 FROM sys_dict_item WHERE dict_code='sales_confirm_method' AND item_key='sign' AND tenant_id=1 AND deleted=0);

INSERT INTO sys_dict_item (dict_code,item_key,item_value,label,sort_order,is_active,deleted,tenant_id)
SELECT 'sales_confirm_method','email','邮件确认','邮件确认',2,1,0,1
WHERE NOT EXISTS (SELECT 1 FROM sys_dict_item WHERE dict_code='sales_confirm_method' AND item_key='email' AND tenant_id=1 AND deleted=0);

INSERT INTO sys_dict_item (dict_code,item_key,item_value,label,sort_order,is_active,deleted,tenant_id)
SELECT 'sales_confirm_method','wechat','微信确认','微信确认',3,1,0,1
WHERE NOT EXISTS (SELECT 1 FROM sys_dict_item WHERE dict_code='sales_confirm_method' AND item_key='wechat' AND tenant_id=1 AND deleted=0);

INSERT INTO sys_dict_item (dict_code,item_key,item_value,label,sort_order,is_active,deleted,tenant_id)
SELECT 'sales_confirm_method','phone','电话确认','电话确认',4,1,0,1
WHERE NOT EXISTS (SELECT 1 FROM sys_dict_item WHERE dict_code='sales_confirm_method' AND item_key='phone' AND tenant_id=1 AND deleted=0);

INSERT INTO sys_dict_item (dict_code,item_key,item_value,label,sort_order,is_active,deleted,tenant_id)
SELECT 'sales_confirm_method','other','其他','其他',5,1,0,1
WHERE NOT EXISTS (SELECT 1 FROM sys_dict_item WHERE dict_code='sales_confirm_method' AND item_key='other' AND tenant_id=1 AND deleted=0);

SELECT dict_code, item_key, item_value, label, sort_order, is_active
FROM sys_dict_item WHERE dict_code='sales_confirm_method' AND deleted=0 ORDER BY sort_order;
