-- dev-20261215-027：油墨库位独立菜单 + ink_batch.location_id 权威位置引用（tank_no 兼容双写）。
-- 编号说明：账本最大号 520、目录最大号 521（521 为在制迁移，本卡顺延取 522）；执行前按 scripts/db-migrate.sh --status 复核。
-- 口径：
--   ① 油墨管理(477)下新增“油墨库位”C菜单（path location、views/ink/location/index.vue、perms ink:view、route_name InkLocation、order_num 35）；
--   ② 给现有拥有 ink:view 菜单的角色补授新菜单；已有授权幂等跳过；
--   ③ ink_batch 增 location_id（BIGINT NULL，FK 引用 inventory_storage_location.location_id），权威为 location_id；
--      当前油墨批次 0 条，不回填；保存/移库由后端双写 tank_no=库位编码兼容旧读；
--   ④ 刷新 ink_location_occupancy 视图按 location_id 关联可用批次；
--   ⑤ 不改库存表/库存流水、不改 WH-INK 库位数据。
-- 幂等：菜单/path、角色授权、列、索引、FK 均先查后建；可重复执行。
-- 回滚：删除新菜单及 sys_role_menu 授权；DROP VIEW 后按 501 定义重建；ALTER TABLE ink_batch DROP FOREIGN KEY fk_ink_batch_location, DROP INDEX idx_ink_batch_location, DROP COLUMN location_id。回滚前须确认无新油墨批次引用 location_id。
-- risk: medium（新增列/引用不改既有数据；菜单与授权幂等新增）。
SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

SET @has_location_id := (
  SELECT COUNT(1) FROM information_schema.COLUMNS
   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ink_batch' AND COLUMN_NAME = 'location_id'
);
SET @ddl := IF(@has_location_id = 0,
  'ALTER TABLE ink_batch ADD COLUMN location_id BIGINT NULL COMMENT ''油墨位置权威引用 inventory_storage_location.location_id；tank_no 双写兼容旧读'' AFTER tank_no',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @has_location_index := (
  SELECT COUNT(1) FROM information_schema.STATISTICS
   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ink_batch' AND INDEX_NAME = 'idx_ink_batch_location'
);
SET @ddl := IF(@has_location_index = 0,
  'ALTER TABLE ink_batch ADD KEY idx_ink_batch_location(location_id)',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @has_location_fk := (
  SELECT COUNT(1) FROM information_schema.TABLE_CONSTRAINTS
   WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'ink_batch' AND CONSTRAINT_NAME = 'fk_ink_batch_location'
);
SET @ddl := IF(@has_location_fk = 0,
  'ALTER TABLE ink_batch ADD CONSTRAINT fk_ink_batch_location FOREIGN KEY(location_id) REFERENCES inventory_storage_location(location_id)',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

CREATE OR REPLACE VIEW ink_location_occupancy AS
 SELECT p.location_id,b.batch_id FROM ink_location p JOIN ink_batch b ON b.location_id=p.location_id AND b.status='AVAILABLE';

DELIMITER $$
DROP PROCEDURE IF EXISTS jjx_ink_location_menu_522$$
CREATE PROCEDURE jjx_ink_location_menu_522()
BEGIN
  DECLARE ink_parent BIGINT;
  SELECT MIN(menu_id) INTO ink_parent FROM sys_menu WHERE parent_id=0 AND TRIM(BOTH '/' FROM path)='ink';
  IF ink_parent IS NULL THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='请先执行499油墨管理菜单迁移'; END IF;
  INSERT INTO sys_menu(menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,ancestors,route_name,requires_auth,sort,create_by,create_time,remark)
  SELECT '油墨库位',ink_parent,35,'location','views/ink/location/index.vue','1','0','C','0','0','ink:view','Box',CONCAT('0,',ink_parent),'InkLocation','1',35,'ink-field',NOW(),'dev-20261215-027：油墨位置独立菜单'
  WHERE NOT EXISTS(SELECT 1 FROM sys_menu WHERE parent_id=ink_parent AND path='location');
  INSERT INTO sys_role_menu(role_id,menu_id)
  SELECT DISTINCT rm.role_id,m.menu_id
  FROM sys_role_menu rm
  JOIN sys_menu src ON src.menu_id=rm.menu_id AND src.perms='ink:view'
  JOIN sys_menu m ON m.parent_id=ink_parent AND m.path='location'
  WHERE NOT EXISTS(SELECT 1 FROM sys_role_menu existing WHERE existing.role_id=rm.role_id AND existing.menu_id=m.menu_id);
END$$
DELIMITER ;
CALL jjx_ink_location_menu_522();
DROP PROCEDURE jjx_ink_location_menu_522;
