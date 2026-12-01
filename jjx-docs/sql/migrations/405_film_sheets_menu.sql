-- 菲林片菜单（dev-20261201-001）
INSERT INTO sys_menu(parent_id, menu_name, order_num, path, component, menu_type, visible, status, perms, icon, ancestors, create_by, create_time)
SELECT 90, '菲林片', 8, 'film-sheets', 'views/product/film/sheets/index.vue', 'C', '0', '0',
       'engineering:film:view', 'Grid', '0,90', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE parent_id=90 AND path='film-sheets');

INSERT INTO sys_role_menu(role_id, menu_id)
SELECT r.role_id, m.menu_id
FROM (SELECT 1 AS role_id UNION ALL SELECT 16 UNION ALL SELECT 17 UNION ALL SELECT 18) r
JOIN sys_menu m ON m.parent_id=90 AND m.path='film-sheets'
WHERE NOT EXISTS (SELECT 1 FROM sys_role_menu x WHERE x.role_id=r.role_id AND x.menu_id=m.menu_id);

SELECT menu_id,parent_id,menu_name,path,visible,status FROM sys_menu WHERE path='film-sheets';
