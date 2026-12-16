-- 536_film_location.sql
-- 任务码 dev-20261216-031（2026-12-16）：菲林回片登记位置改造（标准库位 + 小格号）与「菲林库位」菜单。
-- 编号说明（2026-12-16 只读复核）：目标库 ops.schema.applied / ops.schema.version 最大号 = 535，
--   migrations 目录现存最大号 = 535（applied/535_fix_menu_ancestors_441.sql），故取 536。
-- 口径：
--   ① film_copy 增 location_id BIGINT NULL（标准库位ID，仅引用 WH-FLM 启用末级位）与
--      slot_no INT NULL（小格号 1-99，空=整个大格）；不建 (location_id, slot_no) 唯一约束
--      （同格同小格号允许多条菲林）；
--   ② 旧 location 文本保留为历史，不回填、不清空，新流程不再写入；
--   ③ 菲林中心顶层菜单（route_name=FilmCenter，当前 menu_id=510，名称现为「菲林网版」）下新增
--      「菲林库位」C 菜单：path=location、component=views/inventory/warehouse/location.vue、
--      route_name=FilmLocation、perms=inventory:storage-location:view、排序 115；
--   ④ 「菲林库位」下新增 6 个 F 按钮，沿用 inventory:storage-location:{add,edit,delete,view,export,import}；
--   ⑤ 授权给当前拥有「菲林底片」菜单（route_name=FilmCenterCopies）的角色（执行前为 1,16,17,18）；
--      不新增/删除角色原有其它菜单授权。
-- 幂等：列、检查约束、菜单、按钮、授权均先查后建；可重复执行，结果不变。
-- 回滚：删除新菜单及其 sys_role_menu 授权与 F 按钮；
--       ALTER TABLE film_copy DROP CHECK chk_film_copy_slot, DROP COLUMN slot_no, DROP COLUMN location_id。
-- 影响范围：film_copy（仅加两列 + 范围检查约束，不改既有数据）；sys_menu（新增 1 个 C + 6 个 F）；
--   sys_role_menu（按拥有菲林底片的角色补授新菜单/按钮）。不触碰库存表、不改其它菜单。
-- 执行纪律：属高风险（写 sys_menu/sys_role_menu 且改表结构），须 Owner 手工全库备份后通过
--   scripts/db-migrate.sh 执行：bash scripts/db-migrate.sh 536_film_location.sql --yes
--   --task dev-20261216-031 --backup <手工全库备份.sql>
-- risk: high
SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

-- 1) film_copy.location_id
SET @has_location_id := (
  SELECT COUNT(1) FROM information_schema.COLUMNS
   WHERE TABLE_SCHEMA = DATABASE()
     AND TABLE_NAME = 'film_copy'
     AND COLUMN_NAME = 'location_id'
);
SET @ddl := IF(@has_location_id = 0,
  'ALTER TABLE film_copy ADD COLUMN location_id BIGINT NULL COMMENT ''标准库位ID（inventory_storage_location.location_id，仅 WH-FLM 启用末级位）'' AFTER location',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 2) film_copy.slot_no（1-99，空=整个大格）
SET @has_slot_no := (
  SELECT COUNT(1) FROM information_schema.COLUMNS
   WHERE TABLE_SCHEMA = DATABASE()
     AND TABLE_NAME = 'film_copy'
     AND COLUMN_NAME = 'slot_no'
);
SET @ddl := IF(@has_slot_no = 0,
  'ALTER TABLE film_copy ADD COLUMN slot_no INT NULL COMMENT ''小格号 1-99，空=整个大格'' AFTER location_id',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 3) film_copy.slot_no 范围约束（不建唯一约束）
SET @has_slot_check := (
  SELECT COUNT(1) FROM information_schema.TABLE_CONSTRAINTS
   WHERE CONSTRAINT_SCHEMA = DATABASE()
     AND TABLE_NAME = 'film_copy'
     AND CONSTRAINT_NAME = 'chk_film_copy_slot'
);
SET @ddl := IF(@has_slot_check = 0,
  'ALTER TABLE film_copy ADD CONSTRAINT chk_film_copy_slot CHECK (slot_no IS NULL OR (slot_no >= 1 AND slot_no <= 99))',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 4) 菲林库位菜单 + 6 个 F 按钮 + 按菲林底片角色授权
DELIMITER $$
DROP PROCEDURE IF EXISTS jjx_film_location_536$$
CREATE PROCEDURE jjx_film_location_536()
BEGIN
  DECLARE film_parent BIGINT DEFAULT NULL;
  DECLARE film_location BIGINT DEFAULT NULL;

  SELECT menu_id INTO film_parent FROM sys_menu WHERE route_name = 'FilmCenter' ORDER BY menu_id LIMIT 1;
  IF film_parent IS NULL THEN
    SELECT menu_id INTO film_parent FROM sys_menu
     WHERE parent_id = 0 AND TRIM(BOTH '/' FROM path) = 'film-center'
     ORDER BY menu_id LIMIT 1;
  END IF;
  IF film_parent IS NULL THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = '未找到菲林中心顶层菜单（route_name=FilmCenter）';
  END IF;

  INSERT INTO sys_menu(menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,ancestors,route_name,requires_auth,sort,create_by,create_time,update_by,update_time,remark)
  SELECT '菲林库位',film_parent,115,'location','views/inventory/warehouse/location.vue','1','0','C','0','0','inventory:storage-location:view','Location',
         CONCAT('0,',film_parent),'FilmLocation','1',115,'film-pos',NOW(),'film-pos',NOW(),
         'dev-20261216-031：菲林库位（复用仓库位置页，锁 WH-FLM）'
  FROM DUAL
  WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE route_name = 'FilmLocation');

  SELECT menu_id INTO film_location FROM sys_menu WHERE route_name = 'FilmLocation' ORDER BY menu_id LIMIT 1;

  UPDATE sys_menu
     SET menu_name = '菲林库位',
         parent_id = film_parent,
         order_num = 115,
         path = 'location',
         component = 'views/inventory/warehouse/location.vue',
         menu_type = 'C',
         visible = '0',
         status = '0',
         perms = 'inventory:storage-location:view',
         icon = 'Location',
         ancestors = CONCAT('0,',film_parent),
         route_name = 'FilmLocation',
         requires_auth = '1',
         sort = 115,
         update_by = 'film-pos',
         update_time = NOW()
   WHERE menu_id = film_location;

  INSERT INTO sys_menu(menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,ancestors,route_name,requires_auth,sort,create_by,create_time,update_by,update_time,remark)
  SELECT b.menu_name,film_location,b.order_num,NULL,NULL,'1','0','F','1','0',b.perms,NULL,
         CONCAT('0,',film_parent,',',film_location),NULL,'1',0,'film-pos',NOW(),'film-pos',NOW(),b.remark
  FROM (
    SELECT '新增位置' AS menu_name, 1 AS order_num, 'inventory:storage-location:add' AS perms, 'dev-20261216-031：菲林库位新增位置' AS remark
    UNION ALL SELECT '编辑位置', 2, 'inventory:storage-location:edit', 'dev-20261216-031：菲林库位编辑位置'
    UNION ALL SELECT '删除位置', 3, 'inventory:storage-location:delete', 'dev-20261216-031：菲林库位删除位置'
    UNION ALL SELECT '位置查看', 4, 'inventory:storage-location:view', 'dev-20261216-031：菲林库位查看位置'
    UNION ALL SELECT '导出位置', 5, 'inventory:storage-location:export', 'dev-20261216-031：菲林库位导出位置'
    UNION ALL SELECT '导入位置', 6, 'inventory:storage-location:import', 'dev-20261216-031：菲林库位导入位置'
  ) b
  WHERE NOT EXISTS (
    SELECT 1 FROM sys_menu m
     WHERE m.parent_id = film_location AND m.menu_type = 'F' AND m.perms = b.perms
  );

  INSERT INTO sys_role_menu(role_id,menu_id)
  SELECT DISTINCT rm.role_id, m.menu_id
  FROM sys_role_menu rm
  JOIN sys_menu film_copy_menu
    ON film_copy_menu.menu_id = rm.menu_id
   AND film_copy_menu.route_name = 'FilmCenterCopies'
  JOIN sys_menu m
    ON m.menu_id = film_location
    OR (m.parent_id = film_location AND m.menu_type = 'F'
        AND m.perms IN ('inventory:storage-location:add','inventory:storage-location:edit',
                        'inventory:storage-location:delete','inventory:storage-location:view',
                        'inventory:storage-location:export','inventory:storage-location:import'))
  WHERE NOT EXISTS (
    SELECT 1 FROM sys_role_menu existing
     WHERE existing.role_id = rm.role_id AND existing.menu_id = m.menu_id
  );
END$$
DELIMITER ;
CALL jjx_film_location_536();
DROP PROCEDURE jjx_film_location_536;
