-- 463_delete_change_entry_menus.sql
-- 任务码：dev-20261208-139
-- 目的：变更需求入口收敛到「工程管理→变更需求」后，清理残留菜单与按钮权限：
--   1) 变更单（组件 views/film-center/changes/index.vue 已删除，页面已不存在）；
--   2) 派单（perms=sales:sample:dispatch，样品单操作栏派单入口已移除）；
--   3) 发起变更需求（perms=engineering:change:add，样品单入口已移除）。
-- 影响：只删菜单与角色绑定，不动业务数据；后续恢复入口需重建菜单并重新授权。
-- 幂等：是（按 perms/component 定位，重复执行删除 0 行）。
-- 回滚：按 458_sample_dispatch_and_change_entry.sql 重建菜单并重新绑定角色。
SET NAMES utf8mb4;

DELETE rm FROM sys_role_menu rm
JOIN sys_menu m ON m.menu_id = rm.menu_id
WHERE m.perms IN ('sales:sample:dispatch', 'engineering:change:add')
   OR m.component = 'views/film-center/changes/index.vue';

DELETE FROM sys_menu
WHERE perms IN ('sales:sample:dispatch', 'engineering:change:add')
   OR component = 'views/film-center/changes/index.vue';