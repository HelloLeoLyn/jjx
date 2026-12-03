-- 下线旧菲林三菜单（任务码 dev-20261203-003）
-- 语义按本库现状：sys_menu.visible = '0' 显示 / '1' 隐藏（与迁移 416 同口径）。
-- 只隐藏菜单：不删 sys_menu 行、不改 path/component/perms/status，sys_role_menu 授权保留以便回滚。
-- 旧页面路由仍可直接访问，仅侧边栏入口下线。
-- 回滚：UPDATE sys_menu SET visible='0' WHERE menu_id IN (443,444,445);

UPDATE sys_menu SET visible='1' WHERE menu_id IN (443,444,445) AND visible='0';

SELECT menu_id, menu_name, path, visible, status FROM sys_menu WHERE menu_id IN (443,444,445,446,447,448) ORDER BY menu_id;
