-- 012 订单交接/工程任务测试数据（仅 dev 库；幂等，可重复执行）
-- 账号初始密码：Test@123456（bcrypt $2a$），测试后按 cleanup 脚本停用/删除。
SET NAMES utf8mb4;

-- 1) 测试账号（不借现有员工账号）
INSERT INTO sys_user(user_name,nick_name,user_type,password,status,del_flag,create_by,create_time,update_by,update_time,remark)
SELECT 'qa_sales','QA销售',NULL,'$2a$10$pTgkXdqq0a3pl7PHeRvYA..MjwT/sh0hneMGqNXOZ2iu2qgwiWlsy',0,'0','lead',NOW(),'lead',NOW(),'TEST-012 订单交接测试账号'
WHERE NOT EXISTS (SELECT 1 FROM sys_user WHERE user_name='qa_sales');
INSERT INTO sys_user(user_name,nick_name,user_type,password,status,del_flag,create_by,create_time,update_by,update_time,remark)
SELECT 'qa_audit','QA审核',NULL,'$2a$10$pTgkXdqq0a3pl7PHeRvYA..MjwT/sh0hneMGqNXOZ2iu2qgwiWlsy',0,'0','lead',NOW(),'lead',NOW(),'TEST-012 订单交接测试账号'
WHERE NOT EXISTS (SELECT 1 FROM sys_user WHERE user_name='qa_audit');
INSERT INTO sys_user(user_name,nick_name,user_type,password,status,del_flag,create_by,create_time,update_by,update_time,remark)
SELECT 'qa_eng','QA工程',NULL,'$2a$10$pTgkXdqq0a3pl7PHeRvYA..MjwT/sh0hneMGqNXOZ2iu2qgwiWlsy',0,'0','lead',NOW(),'lead',NOW(),'TEST-012 订单交接测试账号'
WHERE NOT EXISTS (SELECT 1 FROM sys_user WHERE user_name='qa_eng');
INSERT INTO sys_user(user_name,nick_name,user_type,password,status,del_flag,create_by,create_time,update_by,update_time,remark)
SELECT 'qa_mgr','QA工程主管',NULL,'$2a$10$pTgkXdqq0a3pl7PHeRvYA..MjwT/sh0hneMGqNXOZ2iu2qgwiWlsy',0,'0','lead',NOW(),'lead',NOW(),'TEST-012 订单交接测试账号'
WHERE NOT EXISTS (SELECT 1 FROM sys_user WHERE user_name='qa_mgr');
INSERT INTO sys_user(user_name,nick_name,user_type,password,status,del_flag,create_by,create_time,update_by,update_time,remark)
SELECT 'qa_receipt','QA回签',NULL,'$2a$10$pTgkXdqq0a3pl7PHeRvYA..MjwT/sh0hneMGqNXOZ2iu2qgwiWlsy',0,'0','lead',NOW(),'lead',NOW(),'TEST-012 订单交接测试账号'
WHERE NOT EXISTS (SELECT 1 FROM sys_user WHERE user_name='qa_receipt');
INSERT INTO sys_user(user_name,nick_name,user_type,password,status,del_flag,create_by,create_time,update_by,update_time,remark)
SELECT 'qa_none','QA无权限',NULL,'$2a$10$pTgkXdqq0a3pl7PHeRvYA..MjwT/sh0hneMGqNXOZ2iu2qgwiWlsy',0,'0','lead',NOW(),'lead',NOW(),'TEST-012 订单交接测试账号'
WHERE NOT EXISTS (SELECT 1 FROM sys_user WHERE user_name='qa_none');
INSERT INTO sys_user(user_name,nick_name,user_type,password,status,del_flag,create_by,create_time,update_by,update_time,remark)
SELECT 'qa_waive','QA免确认',NULL,'$2a$10$pTgkXdqq0a3pl7PHeRvYA..MjwT/sh0hneMGqNXOZ2iu2qgwiWlsy',0,'0','lead',NOW(),'lead',NOW(),'TEST-012 订单交接测试账号'
WHERE NOT EXISTS (SELECT 1 FROM sys_user WHERE user_name='qa_waive');

-- 2) 专用免确认角色（只授订单查看 + 免确认审批）
INSERT INTO sys_role(role_name,role_key,role_sort,data_scope,status,del_flag,create_by,create_time,update_by,update_time,remark)
SELECT 'TEST QA 免确认','TEST-QA-WAIVE',99,'1','0','0','lead',NOW(),'lead',NOW(),'TEST-012 仅测试，不授生产角色'
WHERE NOT EXISTS (SELECT 1 FROM sys_role WHERE role_key='TEST-QA-WAIVE');
SET @waive_role := (SELECT role_id FROM sys_role WHERE role_key='TEST-QA-WAIVE');
INSERT INTO sys_role_menu(role_id,menu_id)
SELECT @waive_role,16 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM sys_role_menu WHERE role_id=@waive_role AND menu_id=16);
INSERT INTO sys_role_menu(role_id,menu_id)
SELECT @waive_role,471 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM sys_role_menu WHERE role_id=@waive_role AND menu_id=471);

-- 3) 账号-角色
INSERT INTO sys_user_role(user_id,role_id)
SELECT u.user_id,20 FROM sys_user u WHERE u.user_name='qa_sales'
  AND NOT EXISTS (SELECT 1 FROM sys_user_role x WHERE x.user_id=u.user_id AND x.role_id=20);
INSERT INTO sys_user_role(user_id,role_id)
SELECT u.user_id,21 FROM sys_user u WHERE u.user_name='qa_audit'
  AND NOT EXISTS (SELECT 1 FROM sys_user_role x WHERE x.user_id=u.user_id AND x.role_id=21);
INSERT INTO sys_user_role(user_id,role_id)
SELECT u.user_id,17 FROM sys_user u WHERE u.user_name='qa_eng'
  AND NOT EXISTS (SELECT 1 FROM sys_user_role x WHERE x.user_id=u.user_id AND x.role_id=17);
INSERT INTO sys_user_role(user_id,role_id)
SELECT u.user_id,16 FROM sys_user u WHERE u.user_name='qa_mgr'
  AND NOT EXISTS (SELECT 1 FROM sys_user_role x WHERE x.user_id=u.user_id AND x.role_id=16);
INSERT INTO sys_user_role(user_id,role_id)
SELECT u.user_id,20 FROM sys_user u WHERE u.user_name='qa_receipt'
  AND NOT EXISTS (SELECT 1 FROM sys_user_role x WHERE x.user_id=u.user_id AND x.role_id=20);
INSERT INTO sys_user_role(user_id,role_id)
SELECT u.user_id,@waive_role FROM sys_user u WHERE u.user_name='qa_waive'
  AND NOT EXISTS (SELECT 1 FROM sys_user_role x WHERE x.user_id=u.user_id AND x.role_id=@waive_role);

-- 4) 已发布规范 + DOCSET_JSON（仅产品 1）
INSERT INTO product_work_spec_version(product_id,version_no,status,change_summary,published_at,published_by,create_by,create_time,update_by,update_time,deleted,output_type)
SELECT 1,'TEST-V1','PUBLISHED','TEST-012 测试规范',NOW(),'lead','lead',NOW(),'lead',NOW(),0,'PRODUCT'
WHERE NOT EXISTS (SELECT 1 FROM product_work_spec_version WHERE product_id=1 AND version_no='TEST-V1' AND deleted=0);
SET @spec_id := (SELECT id FROM product_work_spec_version WHERE product_id=1 AND version_no='TEST-V1' AND deleted=0 LIMIT 1);
INSERT INTO product_work_spec_item(spec_version_id,resource_type,snapshot_json,content_hash,sort_order,create_by,create_time)
SELECT @spec_id,'DOCSET_JSON',
       '{"product":{"specJson":"{}"},"spec":{"engineeringRequirements":"TEST-012"},"bom":[],"routing":[]}',
       SHA2('{"product":{"specJson":"{}"},"spec":{"engineeringRequirements":"TEST-012"},"bom":[],"routing":[]}',256),
       0,'lead',NOW()
WHERE NOT EXISTS (SELECT 1 FROM product_work_spec_item WHERE spec_version_id=@spec_id AND resource_type='DOCSET_JSON');

-- 5) 测试订单（从现有订单 1 复制，不改原单）
DROP PROCEDURE IF EXISTS tmp_make_test_order_012;
DELIMITER $$
CREATE PROCEDURE tmp_make_test_order_012(IN p_no VARCHAR(50), IN p_status TINYINT)
BEGIN
  IF NOT EXISTS (SELECT 1 FROM sales_order WHERE order_no=p_no) THEN
    INSERT INTO sales_order(
      trace_id,order_no,quotation_id,customer_id,customer_name,customer_short_name,contact_person,contact_phone,
      order_date,delivery_date,order_type,order_status,prod_status,is_urgent,urgent_reason,currency,exchange_rate,
      payment_terms,delivery_terms,delivery_address,total_amount,shipping_fee,tax_rate,tax_amount,total_amount_with_tax,
      discount_rate,discount_amount,final_amount,payment_status,paid_amount,unpaid_amount,total_quantity,shipped_quantity,
      material_reserve_flag,material_reserve_time,material_reserve_by,material_reserve_expire,produced_quantity,
      sales_manager_id,sales_manager_name,remark,create_by,create_time,update_by,update_time,deleted,
      handover_note,sample_create_error,work_item_dispatch_error)
    SELECT NULL,p_no,quotation_id,customer_id,customer_name,customer_short_name,contact_person,contact_phone,
      order_date,delivery_date,order_type,p_status,prod_status,is_urgent,urgent_reason,currency,exchange_rate,
      payment_terms,delivery_terms,delivery_address,total_amount,shipping_fee,tax_rate,tax_amount,total_amount_with_tax,
      discount_rate,discount_amount,final_amount,payment_status,paid_amount,unpaid_amount,total_quantity,shipped_quantity,
      material_reserve_flag,NULL,NULL,NULL,produced_quantity,
      sales_manager_id,sales_manager_name,remark,'lead',NOW(),'lead',NOW(),0,
      NULL,NULL,NULL
    FROM sales_order WHERE order_id=1;
    SET @new_oid := LAST_INSERT_ID();
    INSERT INTO sales_order_product(
      quantity,amount,order_id,product_id,unit,unit_price,product_code,product_name,remark,specification,
      customer_material_no,customer_version,change_description,line_remark,work_spec_version_id,delivery_days,
      estimated_delivery_date,need_sample)
    SELECT quantity,amount,@new_oid,product_id,unit,unit_price,product_code,product_name,remark,specification,
      customer_material_no,NULL,NULL,line_remark,NULL,delivery_days,estimated_delivery_date,0
    FROM sales_order_product WHERE order_id=1;
  END IF;
END$$
DELIMITER ;
CALL tmp_make_test_order_012('TEST-EMPTY-01',1);
CALL tmp_make_test_order_012('TEST-MIX-01',1);
CALL tmp_make_test_order_012('TEST-DUP-01',1);
CALL tmp_make_test_order_012('TEST-REJECT-01',5);
CALL tmp_make_test_order_012('TEST-CANCEL-01',1);
DROP PROCEDURE IF EXISTS tmp_make_test_order_012;

-- 6) 混合订单：第一条明细绑定 TEST-V1，第二条保持无规范
SET @mix_oid := (SELECT order_id FROM sales_order WHERE order_no='TEST-MIX-01');
SET @mix_item := (SELECT id FROM sales_order_product WHERE order_id=@mix_oid ORDER BY id LIMIT 1);
UPDATE sales_order_product SET work_spec_version_id=@spec_id WHERE id=@mix_item;

-- 7) 重复明细订单：同产品 1 两行
SET @dup_oid := (SELECT order_id FROM sales_order WHERE order_no='TEST-DUP-01');
INSERT INTO sales_order_product(
  quantity,amount,order_id,product_id,unit,unit_price,product_code,product_name,remark,specification,
  customer_material_no,customer_version,change_description,line_remark,work_spec_version_id,delivery_days,
  estimated_delivery_date,need_sample)
SELECT quantity,amount,@dup_oid,product_id,unit,unit_price,product_code,product_name,remark,specification,
  customer_material_no,NULL,NULL,line_remark,NULL,delivery_days,estimated_delivery_date,0
FROM sales_order_product WHERE order_id=@dup_oid AND product_id=1
  AND (SELECT COUNT(*) FROM sales_order_product WHERE order_id=@dup_oid AND product_id=1) < 2
LIMIT 1;
