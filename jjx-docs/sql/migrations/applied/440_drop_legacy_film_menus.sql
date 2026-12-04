-- 440 物理删除旧印刷模型三菜单（任务码 dev-20261204-005）
-- 背景：用户 2026-12-04 明确“物理删除”。443 菲林片（旧）/444 菲林图案（旧）/445 菲林档案（旧）
--       已由迁移 428 隐藏，对应页面已改为跳转（提交 87b89f3d），新三入口 446 样式 / 447 菲林档案 /
--       448 实体底片 承载同一 engineering:film:view 授权（角色 1/16/17/18 均已授 446-448）。
-- 前置：今日全库备份 jjx_erp_db_backup_20261204-1125.sql（排除 hr_employee）。
-- 影响：只删 3 条 C 类菜单与 12 条角色授权；不动 446/447/448 及其授权；三菜单无子菜单。
-- 回滚：恢复当日全库备份；或按下面注释的原始字段值重建（menu_id 需重新分配并重挂授权）。
--   (443,'菲林片（旧）',90,20,'film-sheets','views/product/film/sheets/index.vue','C','1','0','engineering:film:view','Grid','0,90')
--   (444,'菲林图案（旧）',90,20,'film-patterns','views/product/film/patterns/index.vue','C','1','0','engineering:film:view','Picture','0,90')
--   (445,'菲林档案（旧）',90,20,'film-layouts','views/product/film/layouts/index.vue','C','1','0','engineering:film:view','Files','0,90')

DELETE FROM sys_role_menu WHERE menu_id IN (443,444,445);

DELETE FROM sys_menu WHERE menu_id IN (443,444,445) AND menu_type='C' AND visible='1';

SELECT (SELECT COUNT(*) FROM sys_menu WHERE menu_id IN (443,444,445)) AS legacy_menus_left,
       (SELECT COUNT(*) FROM sys_role_menu WHERE menu_id IN (443,444,445)) AS legacy_grants_left,
       (SELECT COUNT(*) FROM sys_menu WHERE menu_id IN (446,447,448)) AS new_menus,
       (SELECT COUNT(*) FROM sys_role_menu WHERE menu_id IN (446,447,448)) AS new_grants;
