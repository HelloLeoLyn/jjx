-- dev-20261209-020：审核临时工序（427）补授 ENGINEERING 审核员（角色 18）。
-- 依据：用户 2026-12-09 对「427 是否补授 18」选择 A（补授）。
-- 现状：427 perms=product:standardProcess:approve，仅角色 1 持有；18 已持有标准工序页 67，看不到审核按钮。
-- risk: low（只新增一条 sys_role_menu，不动菜单、不动其它角色）
-- 前置：用户手工备份；用 scripts/db-migrate.sh 执行、记账、归档。
-- 回退：DELETE FROM sys_role_menu WHERE role_id=18 AND menu_id=427;
SET NAMES utf8mb4;

INSERT INTO sys_role_menu(role_id, menu_id)
SELECT 18, 427 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM sys_role_menu WHERE role_id=18 AND menu_id=427);
