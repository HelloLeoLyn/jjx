-- dev-20261209-016 后续：网版/网框合并入口。
-- 1) 441 网框与绷网从侧栏隐藏（页面与权限保留，作为「网版」页内的“网框与绷网”页签）；
-- 2) 463 网版菜单的查看权限从 engineering:film:view 收口到 engineering:screen-resource:view；
-- 3) 给仍持有 463 的角色补 screen-resource:view（保持 1/16/17/18 的现有可见性）。
UPDATE sys_menu SET visible='1', update_by='lead', update_time=NOW() WHERE menu_id=441;
UPDATE sys_menu SET perms='engineering:screen-resource:view', update_by='lead', update_time=NOW() WHERE menu_id=463;

INSERT INTO sys_role_menu(role_id,menu_id)
SELECT rm.role_id, view_menu.menu_id
FROM sys_role_menu rm
JOIN sys_menu m ON m.menu_id=rm.menu_id AND m.menu_id=463
JOIN sys_menu view_menu ON view_menu.menu_id=441
WHERE NOT EXISTS (
    SELECT 1 FROM sys_role_menu x WHERE x.role_id=rm.role_id AND x.menu_id=view_menu.menu_id
);
