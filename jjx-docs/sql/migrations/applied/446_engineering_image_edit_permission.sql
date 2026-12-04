-- 445_engineering_image_edit_permission.sql
-- 任务：dev-20261204-004
-- 目的：新增 engineering:drawing:edit 权限点（工程图片维护），供图片库写操作使用；不改表结构、不动业务数据。
-- 幂等：菜单按 perms 判重，授权按 (role_id,menu_id) 判重。
-- risk: low
INSERT INTO sys_menu
  (menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,create_by,create_time)
SELECT '工程图片维护',90,7,'','',1,0,'F','0','0','engineering:drawing:edit','#','admin',NOW()
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms='engineering:drawing:edit');

INSERT INTO sys_role_menu (role_id,menu_id)
SELECT rm.role_id,m.menu_id
FROM sys_role_menu rm
JOIN sys_menu m ON m.perms='engineering:drawing:edit'
WHERE rm.menu_id=411
  AND NOT EXISTS (SELECT 1 FROM sys_role_menu x WHERE x.role_id=rm.role_id AND x.menu_id=m.menu_id);
