-- dev-20261213-006：油墨受控位置，复用WH-INK及inventory_storage_location主数据。
-- 只写文件，不执行。Owner明确授权并手工备份（排除hr_employee）后经db-migrate执行。
-- ink_location只放油墨容量/区域扩展；占用是批次当前位置+AVAILABLE状态的VIEW，无第二份占用余额。
-- 新对象准入：独立资源容量/明细关系、批次位置FK、历史移库审计及追溯，不能用字典/库存used_capacity代替。
-- 幂等：新表IF NOT EXISTS、列/约束查information_schema、归类仅处理未管理的旧位置。
-- 旧文本映射保留原文，生成稳定INK-LEGACY编码，不改重量、色号及原有配方履历。
-- 回滚不得直接删位置/移库历史，须核对业务引用后另出补偿迁移。
SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE TABLE IF NOT EXISTS ink_location (
 location_id BIGINT NOT NULL PRIMARY KEY,
 area VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
 capacity INT NOT NULL DEFAULT 1,
 CONSTRAINT fk_ink_location_master FOREIGN KEY(location_id) REFERENCES inventory_storage_location(location_id),
 CONSTRAINT chk_ink_location_capacity CHECK(capacity=1)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE TABLE IF NOT EXISTS ink_location_legacy (
 legacy_text VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL PRIMARY KEY,
 location_id BIGINT NOT NULL,
 KEY idx_ink_legacy_location(location_id),
 CONSTRAINT fk_ink_legacy_location FOREIGN KEY(location_id) REFERENCES inventory_storage_location(location_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE TABLE IF NOT EXISTS ink_location_move (
 move_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,batch_id BIGINT NOT NULL,
 from_location_id BIGINT NULL,to_location_id BIGINT NOT NULL,
 from_code VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL,
 to_code VARCHAR(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
 operator VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
 reason VARCHAR(300) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
 move_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 KEY idx_ink_move_batch(batch_id,move_id),
 KEY idx_ink_move_from(from_location_id,move_id),
 KEY idx_ink_move_to(to_location_id,move_id),
 CONSTRAINT fk_ink_move_batch FOREIGN KEY(batch_id) REFERENCES ink_batch(batch_id),
 CONSTRAINT fk_ink_move_source FOREIGN KEY(from_location_id) REFERENCES inventory_storage_location(location_id),
 CONSTRAINT fk_ink_move_target FOREIGN KEY(to_location_id) REFERENCES inventory_storage_location(location_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
DELIMITER $$
DROP PROCEDURE IF EXISTS jjx_ink_location_501$$
CREATE PROCEDURE jjx_ink_location_501()
BEGIN
 DECLARE ink_warehouse BIGINT;
 DECLARE ink_parent BIGINT;
 SELECT MIN(menu_id) INTO ink_parent FROM sys_menu WHERE parent_id=0 AND TRIM(BOTH '/' FROM path)='ink';
 IF ink_parent IS NULL THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='请先执行499油墨管理菜单'; END IF;
 SELECT MIN(warehouse_id) INTO ink_warehouse FROM inventory_warehouse WHERE warehouse_code='WH-INK';
 IF ink_warehouse IS NULL THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='缺少油墨仓WH-INK，请先建仓'; END IF;
 IF EXISTS(SELECT 1 FROM ink_batch WHERE status='AVAILABLE' GROUP BY TRIM(tank_no) HAVING COUNT(*)>1) THEN
   SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='旧位置存在多个可用批次，须先人工拆分归类';
 END IF;
 -- 迁移读模型可多表联查：仅扫描旧批次位置、按编码归类，非运行态业务查询。
 CREATE TEMPORARY TABLE ink_legacy_candidates AS
 SELECT MIN(TRIM(b.tank_no)) AS original_text,CONCAT('INK-LEGACY-',LEFT(SHA2(UPPER(MIN(TRIM(b.tank_no))),256),20)) AS new_code
 FROM ink_batch b WHERE NOT EXISTS(SELECT 1 FROM inventory_storage_location l JOIN ink_location p ON p.location_id=l.location_id WHERE l.location_code=b.tank_no AND l.warehouse_id=ink_warehouse)
 GROUP BY TRIM(b.tank_no);
 IF EXISTS(SELECT 1 FROM ink_legacy_candidates c JOIN inventory_storage_location l ON l.location_code=c.new_code WHERE l.warehouse_id<>ink_warehouse) THEN
   SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='历史归类编码已被其他仓库使用，请先人工核对';
 END IF;
 INSERT INTO inventory_storage_location(warehouse_id,location_code,location_name,status,capacity_enabled,create_by,remark)
 SELECT ink_warehouse,c.new_code,c.original_text,'0',0,'migration-501','旧油墨文本位置归类'
 FROM ink_legacy_candidates c WHERE NOT EXISTS(SELECT 1 FROM inventory_storage_location l WHERE l.location_code=c.new_code);
 INSERT INTO ink_location(location_id,area,capacity)
 SELECT l.location_id,'历史归类',1 FROM inventory_storage_location l JOIN ink_legacy_candidates c ON c.new_code=l.location_code
 WHERE l.warehouse_id=ink_warehouse AND NOT EXISTS(SELECT 1 FROM ink_location p WHERE p.location_id=l.location_id);
 INSERT INTO ink_location_legacy(legacy_text,location_id)
 SELECT c.original_text,l.location_id FROM ink_legacy_candidates c JOIN inventory_storage_location l ON l.location_code=c.new_code
 WHERE NOT EXISTS(SELECT 1 FROM ink_location_legacy a WHERE a.legacy_text=c.original_text);
 INSERT INTO ink_location_move(batch_id,from_location_id,to_location_id,from_code,to_code,operator,reason)
 SELECT b.batch_id,NULL,a.location_id,b.tank_no,l.location_code,'migration-501','旧自由文本位置归类'
 FROM ink_batch b JOIN ink_location_legacy a ON a.legacy_text=TRIM(b.tank_no) JOIN inventory_storage_location l ON l.location_id=a.location_id
 WHERE b.tank_no<>l.location_code;
 UPDATE ink_batch b JOIN ink_location_legacy a ON a.legacy_text=TRIM(b.tank_no) JOIN inventory_storage_location l ON l.location_id=a.location_id
 SET b.tank_no=l.location_code,b.revision=b.revision+1,b.update_by='migration-501',b.update_time=NOW(3) WHERE b.tank_no<>l.location_code;
 DROP TEMPORARY TABLE ink_legacy_candidates;
 IF NOT EXISTS(SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='ink_batch' AND COLUMN_NAME='active_location_code') THEN
  ALTER TABLE ink_batch ADD COLUMN active_location_code VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci GENERATED ALWAYS AS (CASE WHEN status='AVAILABLE' THEN tank_no ELSE NULL END) STORED;
 END IF;
 IF NOT EXISTS(SELECT 1 FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='ink_batch' AND INDEX_NAME='uk_ink_active_location') THEN
  ALTER TABLE ink_batch ADD UNIQUE KEY uk_ink_active_location(active_location_code);
 END IF;
 IF NOT EXISTS(SELECT 1 FROM information_schema.TABLE_CONSTRAINTS WHERE CONSTRAINT_SCHEMA=DATABASE() AND TABLE_NAME='ink_batch' AND CONSTRAINT_NAME='fk_ink_batch_location_code') THEN
  ALTER TABLE ink_batch ADD CONSTRAINT fk_ink_batch_location_code FOREIGN KEY(tank_no) REFERENCES inventory_storage_location(location_code);
 END IF;
 INSERT INTO sys_menu(menu_name,parent_id,path,component,perms,icon,menu_type,visible,status,order_num,ancestors,create_by,create_time,remark)
 SELECT '油墨库存',ink_parent,'stock','views/ink/stock/index.vue','ink:view','Box','C','0','0',30,CONCAT('0,',ink_parent),'Codex',NOW(),'dev-20261213-006，位置页签；色号账由007接入'
 WHERE NOT EXISTS(SELECT 1 FROM sys_menu WHERE parent_id=ink_parent AND path='stock');
 INSERT INTO sys_role_menu(role_id,menu_id)
 SELECT r.role_id,m.menu_id FROM sys_role_menu r JOIN sys_menu m ON m.parent_id=ink_parent AND m.path='stock'
 WHERE r.menu_id=ink_parent AND NOT EXISTS(SELECT 1 FROM sys_role_menu x WHERE x.role_id=r.role_id AND x.menu_id=m.menu_id);
END$$
DELIMITER ;
CALL jjx_ink_location_501();
DROP PROCEDURE jjx_ink_location_501;
CREATE OR REPLACE VIEW ink_location_occupancy AS
 SELECT p.location_id,b.batch_id FROM ink_location p JOIN inventory_storage_location l ON l.location_id=p.location_id
 JOIN ink_batch b ON b.tank_no=l.location_code AND b.status='AVAILABLE';
