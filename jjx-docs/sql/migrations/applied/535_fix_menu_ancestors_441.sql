-- 535_fix_menu_ancestors_441.sql
-- 任务码 dev-20261216-026（2026-12-16，Owner 43A：441 网框与绷网留在工程管理）
-- 背景：534 退役顶层 456「菲林中心」后，441 网框与绷网 仍挂工程管理(90)，
--   但其 ancestors 历史残留 '0,456'（与 parent_id 不一致），修正为 '0,90'。
-- 范围：仅 sys_menu 单行 ancestors；不改 parent_id/path/perms/菜单归属。
-- risk: low
SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

START TRANSACTION;

UPDATE sys_menu
SET ancestors = '0,90',
    update_by = 'film-menu',
    update_time = NOW()
WHERE menu_id = 441
  AND parent_id = 90
  AND ancestors = '0,456';

COMMIT;
