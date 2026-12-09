-- dev-20261209-019：标准工序页面按钮权限与 sys_menu 对齐。
-- 问题：页面与后端用 engineering:standardProcess:add|edit（驼峰），sys_menu 只有 213/214 的短横线旧串，
--       驼峰权限没有菜单行，角色只能授到旧串 → 角色 1/16/17 虽已授权 213/214，按钮仍不可见，接口 403。
-- 处置：把 213/214 的 perms 改成驼峰（既有授权即时生效），不新增重复按钮，不动 sys_role_menu。
-- 依据：用户 2026-12-09 选择「另开卡补」。
-- risk: low（只改两行 perms；不增删菜单、不动授权、不动页面代码）
-- 前置：用户手工备份；用 scripts/db-migrate.sh 执行、记账、归档。本迁移不依赖 473 的执行顺序。
-- 回退：UPDATE sys_menu SET perms='engineering:standard-process:add' WHERE menu_id=213;（214 同理）
SET NAMES utf8mb4;
START TRANSACTION;

UPDATE sys_menu SET perms='engineering:standardProcess:add', update_by='lead', update_time=NOW()
WHERE menu_id=213 AND perms='engineering:standard-process:add';

UPDATE sys_menu SET perms='engineering:standardProcess:edit', update_by='lead', update_time=NOW()
WHERE menu_id=214 AND perms='engineering:standard-process:edit';

COMMIT;
