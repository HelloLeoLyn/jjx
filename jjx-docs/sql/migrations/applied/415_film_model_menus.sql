-- 印刷三对象模型菜单（任务码 dev-20261202-003）
-- 三个入口挂 90 工程管理：样式 / 菲林档案 / 实体底片；权限沿用 engineering:film:view。
INSERT INTO sys_menu(parent_id, menu_name, order_num, path, component, menu_type, visible, status, perms, icon, ancestors, create_by, create_time)
SELECT 90, '样式', 64, 'film-model-styles', 'views/product/film/model/styles/index.vue', 'C', '0', '0',
       'engineering:film:view', 'Brush', '0,90', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE parent_id=90 AND path='film-model-styles');

INSERT INTO sys_menu(parent_id, menu_name, order_num, path, component, menu_type, visible, status, perms, icon, ancestors, create_by, create_time)
SELECT 90, '菲林档案', 65, 'film-model-records', 'views/product/film/model/films/index.vue', 'C', '0', '0',
       'engineering:film:view', 'Files', '0,90', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE parent_id=90 AND path='film-model-records');

INSERT INTO sys_menu(parent_id, menu_name, order_num, path, component, menu_type, visible, status, perms, icon, ancestors, create_by, create_time)
SELECT 90, '实体底片', 66, 'film-model-copies', 'views/product/film/model/copies/index.vue', 'C', '0', '0',
       'engineering:film:view', 'Picture', '0,90', 'admin', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE parent_id=90 AND path='film-model-copies');

INSERT INTO sys_role_menu(role_id, menu_id)
SELECT r.role_id, m.menu_id
FROM (SELECT 1 AS role_id UNION ALL SELECT 16 UNION ALL SELECT 17 UNION ALL SELECT 18) r
JOIN sys_menu m ON m.parent_id=90 AND m.path IN ('film-model-styles','film-model-records','film-model-copies')
WHERE NOT EXISTS (SELECT 1 FROM sys_role_menu x WHERE x.role_id=r.role_id AND x.menu_id=m.menu_id);

SELECT menu_id,menu_name,path FROM sys_menu WHERE parent_id=90 AND path LIKE 'film-model-%';
