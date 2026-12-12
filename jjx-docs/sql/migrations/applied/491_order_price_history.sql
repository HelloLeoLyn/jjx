-- dev-20261212-010：销售订单历史价格分页入口、权限和查询索引。
-- risk: high（涉及 sys_menu / sys_role_menu；仅幂等新增，不改历史业务数据）

SET @has_order_id_index := (
  SELECT COUNT(*) FROM information_schema.statistics
   WHERE table_schema = DATABASE()
     AND table_name = 'sales_order_product'
     AND index_name = 'idx_sales_order_product_order_id'
);
SET @add_order_id_index_sql := IF(
  @has_order_id_index = 0,
  'ALTER TABLE sales_order_product ADD INDEX idx_sales_order_product_order_id (order_id)',
  'SELECT 1'
);
PREPARE stmt FROM @add_order_id_index_sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

INSERT INTO sys_menu(
  menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,
  perms,icon,ancestors,requires_auth,sort,create_by,create_time,update_by,update_time,remark
)
SELECT '订单历史价格',16,1,NULL,NULL,'1','0','F','1','0',
       'sales:order:price-history',NULL,'0,13,16','1',0,'Codex',NOW(),'Codex',NOW(),
       'dev-20261212-010：订单产品明细单价表头历史价格分页入口'
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'sales:order:price-history');

INSERT INTO sys_role_menu(role_id,menu_id)
SELECT roles.role_id,menu.menu_id
  FROM (SELECT 1 AS role_id UNION ALL SELECT 10 UNION ALL SELECT 20 UNION ALL SELECT 21) roles
  JOIN sys_menu menu ON menu.perms = 'sales:order:price-history'
 WHERE NOT EXISTS (
   SELECT 1 FROM sys_role_menu existing
    WHERE existing.role_id = roles.role_id AND existing.menu_id = menu.menu_id
 );
