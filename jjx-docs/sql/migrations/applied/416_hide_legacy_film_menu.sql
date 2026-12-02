-- 下线旧档案菜单：仅隐藏，不删行（任务码 dev-20261201-014）
-- 语义按本库现状：sys_menu.visible = '0' 显示 / '1' 隐藏（共 21 个隐藏菜单均取 '1'）。
-- 因此本迁移把 menu 92 由 '0' 改为 '1'；不改 path/component/perms/status，不删 sys_role_menu 授权，保留回滚能力。
UPDATE sys_menu SET visible='1' WHERE menu_id=92 AND visible='0';

SELECT menu_id,menu_name,path,visible,status FROM sys_menu WHERE menu_id=92;
