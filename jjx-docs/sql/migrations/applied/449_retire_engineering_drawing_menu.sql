-- 449_retire_engineering_drawing_menu.sql
-- 任务：dev-20261204-004
-- 目的：按用户决定停用「工程图纸」菜单（页面标题工程图集），保留「工程图片」；定版走产品作业规范。
-- 做法：软停用（visible=1 隐藏、status=1 停用）+ 移除角色授权，不物理删行，便于回退；不改表结构、不动业务数据。
-- 幂等：重复执行结果一致。
UPDATE sys_menu SET visible='1', status='1' WHERE menu_id IN (411,412);
DELETE FROM sys_role_menu WHERE menu_id IN (411,412);
SELECT menu_id,menu_name,visible,status FROM sys_menu WHERE menu_id IN (411,412,451);
