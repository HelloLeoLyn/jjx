-- 421_engineering_die_drawing_menu.sql
-- dev-20261202-012：刀模图纸附件。附件来源 engineering_die 的写权限=engineering:die-resource:edit（读沿用刀模管理页 :view）。
-- 幂等：菜单按 perms 判重，授权按 (role_id, menu_id) 判重；授权角色与「工艺资源编辑(engineering:resource:edit)」一致。
INSERT INTO sys_menu (menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,create_by,create_time)
SELECT '刀模图纸','375','2','','',1,0,'F','0','0','engineering:die-resource:edit','#','admin',NOW()
 WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms='engineering:die-resource:edit');

INSERT INTO sys_role_menu (role_id,menu_id)
SELECT r.role_id, m.menu_id
  FROM sys_role_menu r
  JOIN sys_menu m ON m.perms='engineering:die-resource:edit'
 WHERE r.menu_id=373
   AND NOT EXISTS (SELECT 1 FROM sys_role_menu x WHERE x.role_id=r.role_id AND x.menu_id=m.menu_id);
