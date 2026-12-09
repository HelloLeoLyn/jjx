-- dev-20261209-016：网框行「制版」独立权限 engineering:screen-resource:make。
-- 只授给现有网版操作角色：超级管理员(1)、ENGINEERING 全权限(16)、业务操作(17)、审核员(18)；
-- 不授给仅能改网框的其它角色，也不授给只有旧「网版管理」查看权的 PRODUCT 角色。
INSERT INTO sys_menu(menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,ancestors,requires_auth,sort,create_by,create_time,update_by,update_time,remark)
SELECT '制版',441,1,NULL,NULL,'1','0','F','1','0','engineering:screen-resource:make',NULL,'0,90,441','1',0,'lead',NOW(),'lead',NOW(),'dev-20261209-016：网框行制版（从底片晒版）'
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms='engineering:screen-resource:make');

INSERT INTO sys_role_menu(role_id,menu_id)
SELECT r.role_id,m.menu_id
FROM (SELECT 1 AS role_id UNION ALL SELECT 16 UNION ALL SELECT 17 UNION ALL SELECT 18) r
JOIN sys_menu m ON m.perms='engineering:screen-resource:make'
WHERE NOT EXISTS (SELECT 1 FROM sys_role_menu rm WHERE rm.role_id=r.role_id AND rm.menu_id=m.menu_id);
