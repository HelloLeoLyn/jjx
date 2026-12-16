-- 534_film_screen_menu.sql
-- 任务码 dev-20261216-026（2026-12-16，Owner 40A/41A/42A/43A）
-- 背景：工程管理(90) 下的菲林/网版 4 个子菜单（457 产品菲林 / 462 菲林底片 / 465 菲林链路 / 463 网版管理）
--   迁出为顶层「菲林网版」；退役隐藏空顶层 456「菲林中心」与旧入口 374「网版管理（旧）」。
-- 口径：
--   ① 退役 456：删 456 的 4 条角色授权（角色 1,16,17,18）与 456 本身；
--   ② 新建顶层 M「菲林网版」：parent_id=0、path=/film-center、component=layout/index.vue、
--      route_name=FilmCenter、icon=Grid、order_num=220、visible=0、status=0、perms=NULL；
--   ③ 457/462/465/463 从 90 改挂新顶层（parent_id=新、ancestors='0,新'）；
--      path/component/perms/route_name/menu_id 不变，sys_role_menu 原授权行不动；
--   ④ 退役 374：先把 438 网版洗版、439 网版检验放行 改挂到 463（menu_id/perms/授权行不变），
--      再删 374 的 7 条角色授权与 374 本身（页面组件仍供刀模台账共用，不删文件）；
--   ⑤ 保留 PRODUCT 角色 12/14/15 的网版查看权：把 463 及新顶层「菲林网版」补授给原拥有 374 的全部角色；
--   ⑥ 新顶层授权给拥有任一菲林/网版子菜单（457/462/465/463）的全部角色；
--   ⑦ 441 网框与绷网 留在工程管理(90) 不动（Owner 43A）。
-- 编号：执行前 ops.schema.version=532、migrations/applied 最大 532 → 534。
-- 幂等：先删旧菜单再建新顶层（按 route_name/path 查重）；更新/授权均带存在性与 NOT EXISTS 守卫；可重复执行。
-- 范围：仅 sys_menu、sys_role_menu；不动其它菜单、不动业务表、不动权限码。
-- 执行：bash scripts/db-migrate.sh jjx-docs/sql/migrations/534_film_screen_menu.sql --yes --task dev-20261216-026 --backup jjx-docs/sql/backups/jjx_erp_db_backup_20261216-1845.sql
-- risk: high（sys_menu / sys_role_menu 权限迁移；执行前请确认手工全库备份）
-- 回滚（手工，仅当迁移导致菜单/权限不可用）：
--   START TRANSACTION;
--   UPDATE sys_menu SET parent_id=90, ancestors='0,90' WHERE menu_id IN (457,462,465,463);
--   UPDATE sys_menu SET parent_id=374, ancestors='0,90,374' WHERE menu_id IN (438,439);
--   INSERT INTO sys_menu(menu_id,menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,ancestors,route_name,requires_auth,sort,create_by,create_time,update_by,update_time,remark)
--     VALUES(456,'菲林中心',0,220,'/film-center','layout/index.vue','1','0','M','1','1',NULL,'Grid','0','FilmCenter','1',0,'admin',NOW(),'admin',NOW(),'');
--   INSERT INTO sys_menu(menu_id,menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,ancestors,route_name,requires_auth,sort,create_by,create_time,update_by,update_time,remark)
--     VALUES(374,'网版管理（旧）',90,25,'screen','views/engineering/resource/index.vue','1','0','C','1','1','engineering:screen-resource:view','Grid','0,90','EngineeringScreenResource','1',2,'Codex',NOW(),'Codex',NOW(),'网框、制版、洗版及维护履历');
--   INSERT IGNORE INTO sys_role_menu(role_id,menu_id) VALUES (1,456),(16,456),(17,456),(18,456);
--   INSERT IGNORE INTO sys_role_menu(role_id,menu_id) SELECT role_id,374 FROM (SELECT 1 role_id UNION ALL SELECT 12 UNION ALL SELECT 14 UNION ALL SELECT 15 UNION ALL SELECT 16 UNION ALL SELECT 17 UNION ALL SELECT 18) r;
--   DELETE FROM sys_role_menu WHERE menu_id IN (SELECT menu_id FROM sys_menu WHERE parent_id=0 AND path='/film-center');
--   DELETE FROM sys_menu WHERE parent_id=0 AND path='/film-center';
--   COMMIT;

SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

START TRANSACTION;

-- 1) 退役旧顶层 456「菲林中心」：先删角色授权，再删菜单
DELETE FROM sys_role_menu WHERE menu_id = 456;
DELETE FROM sys_menu WHERE menu_id = 456 AND menu_name = '菲林中心' AND parent_id = 0;

-- 2) 新建顶层「菲林网版」
INSERT INTO sys_menu(menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,ancestors,route_name,requires_auth,sort,create_by,create_time,update_by,update_time,remark)
SELECT '菲林网版',0,220,'/film-center','layout/index.vue','1','0','M','0','0',NULL,'Grid','0','FilmCenter','1',0,'film-menu',NOW(),'film-menu',NOW(),'dev-20261216-026：菲林与网版顶层菜单'
FROM DUAL
WHERE NOT EXISTS (
  SELECT 1 FROM sys_menu WHERE route_name='FilmCenter' OR (parent_id=0 AND path='/film-center')
);
SET @film_screen := (SELECT menu_id FROM sys_menu WHERE route_name='FilmCenter' ORDER BY menu_id LIMIT 1);

-- 3) 457/462/465/463 改挂新顶层
UPDATE sys_menu
SET parent_id=@film_screen,
    ancestors=CONCAT('0,',@film_screen),
    update_by='film-menu',
    update_time=NOW()
WHERE menu_id IN (457,462,465,463)
  AND @film_screen IS NOT NULL;

-- 4) 438/439 改挂到 463（保留 menu_id/perms/授权）
UPDATE sys_menu
SET parent_id=463,
    ancestors=CONCAT('0,',@film_screen,',463'),
    update_by='film-menu',
    update_time=NOW()
WHERE menu_id IN (438,439)
  AND @film_screen IS NOT NULL;

-- 5) 新顶层授权：拥有任一菲林/网版子菜单的角色
INSERT INTO sys_role_menu(role_id,menu_id)
SELECT DISTINCT rm.role_id, @film_screen
FROM sys_role_menu rm
WHERE rm.menu_id IN (457,462,465,463)
  AND @film_screen IS NOT NULL
  AND NOT EXISTS (
    SELECT 1 FROM sys_role_menu x WHERE x.role_id=rm.role_id AND x.menu_id=@film_screen
  );

-- 6) 42A：原拥有 374 的角色补授 463 与新顶层（12/14/15 保留网版查看权）
INSERT INTO sys_role_menu(role_id,menu_id)
SELECT DISTINCT rm.role_id, 463
FROM sys_role_menu rm
WHERE rm.menu_id=374
  AND @film_screen IS NOT NULL
  AND NOT EXISTS (
    SELECT 1 FROM sys_role_menu x WHERE x.role_id=rm.role_id AND x.menu_id=463
  );

INSERT INTO sys_role_menu(role_id,menu_id)
SELECT DISTINCT rm.role_id, @film_screen
FROM sys_role_menu rm
WHERE rm.menu_id=374
  AND @film_screen IS NOT NULL
  AND NOT EXISTS (
    SELECT 1 FROM sys_role_menu x WHERE x.role_id=rm.role_id AND x.menu_id=@film_screen
  );

-- 7) 退役旧入口 374「网版管理（旧）」：删其角色授权与菜单（438/439 已改挂 463）
DELETE FROM sys_role_menu WHERE menu_id = 374;
DELETE FROM sys_menu WHERE menu_id = 374 AND menu_name = '网版管理（旧）';

COMMIT;
