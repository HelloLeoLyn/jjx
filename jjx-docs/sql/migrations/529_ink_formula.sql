-- dev-20261216-018：油墨标准配方库（按色号维护标准配方，调配页一键带出原料行 / 复制上一罐配方）。
-- 编号说明：核对时 ops.schema.applied 最大号 528、migrations 目录最大号 528，本迁移顺延取 529；
--           执行前请再按 scripts/db-migrate.sh --status 复核，若账本/目录又增长则顺延，不要抢号。
-- 口径：
--   ① 新表 ink_formula（配方头：色号、名称、启用/停用状态、备注、审计列）与 ink_formula_line
--      （原料行：物料ID、物料名称快照、每标准批克数、排序）；同一配方内原料唯一。
--   ② 配方只是调配页填充原料行的模板，不写库存/账本、不触发扣料；扣料仍由调配保存触发（008 口径）。
--   ③ 读接口权限 ink:view，写接口权限 ink:edit；只新增配方库菜单与 ink:edit 按钮，不动既有油墨菜单。
--   ④ 角色授权沿用 525/007 口径：菜单授给现有拥有 ink:view 的角色，配方维护按钮授给现有拥有 ink:edit 的角色。
--   ⑤ 新表在 jjx-docs/sql/00_clean_test_data.sql（第 4 节油墨段）登记 TRUNCATE；在 scripts/model-baseline.json 的
--      approvedNewTables 登记本任务码/日期/提案链接（本迁移）。
-- 幂等：CREATE TABLE IF NOT EXISTS；菜单按 parent_id+path 先查后建；按钮按 parent_id+perms 先查后建；
--       角色授权按 role_id+menu_id 先查后插；可重复执行。
-- 只写不执行：本文件落盘后由 Owner 手工备份（排除 hr_employee）并通过 scripts/db-migrate.sh 执行。
-- 回滚（手工）：确认无配方数据后，先删本迁移新增按钮与配方库菜单的 sys_role_menu、再删 sys_menu；
--   DROP TABLE ink_formula_line; DROP TABLE ink_formula; 不动 477 下既有菜单与任何业务数据。
-- risk: high（新建业务表 + 写 sys_menu / sys_role_menu；执行前需 Owner 手工全库备份，排除 hr_employee）

SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS ink_formula (
  formula_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '配方ID',
  color_no VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '色号（归一后大写，与 ink_batch.color_no 同口径）',
  name VARCHAR(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '配方名称',
  status TINYINT NOT NULL DEFAULT 1 COMMENT '状态：1=启用，0=停用（Common StatusEnum 口径）',
  remark VARCHAR(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL COMMENT '备注',
  create_by VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '创建人账号',
  update_by VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '修改人账号',
  create_time DATETIME(3) NOT NULL COMMENT '创建时间',
  update_time DATETIME(3) NOT NULL COMMENT '修改时间',
  PRIMARY KEY (formula_id),
  KEY idx_ink_formula_color_status (color_no, status, update_time),
  KEY idx_ink_formula_updated (update_time, formula_id),
  CONSTRAINT chk_ink_formula_status CHECK (status IN (0, 1))
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT='油墨标准配方主档（调配页带出模板，不写库存）';

CREATE TABLE IF NOT EXISTS ink_formula_line (
  line_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '配方原料行ID',
  formula_id BIGINT NOT NULL COMMENT '配方ID',
  material_id BIGINT NOT NULL COMMENT '原料物料ID（inventory_material，materialMeta=INK，按克）',
  material_name VARCHAR(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '原料名称快照',
  grams DECIMAL(15,3) NOT NULL COMMENT '每标准批克数（g）',
  sort_order INT NOT NULL DEFAULT 0 COMMENT '原料行排序，从1开始',
  PRIMARY KEY (line_id),
  UNIQUE KEY uk_ink_formula_line_material (formula_id, material_id),
  KEY idx_ink_formula_line_formula (formula_id, sort_order),
  KEY idx_ink_formula_line_material (material_id),
  CONSTRAINT fk_ink_formula_line_formula FOREIGN KEY (formula_id) REFERENCES ink_formula (formula_id),
  CONSTRAINT chk_ink_formula_line_grams CHECK (grams > 0)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT='油墨标准配方原料行（每标准批克数）';

DELIMITER $$
DROP PROCEDURE IF EXISTS jjx_ink_formula_529$$
CREATE PROCEDURE jjx_ink_formula_529()
BEGIN
  DECLARE ink_parent BIGINT;
  DECLARE m_formula BIGINT;
  DECLARE b_edit BIGINT;

  SELECT MIN(menu_id) INTO ink_parent FROM sys_menu WHERE parent_id=0 AND TRIM(BOTH '/' FROM path)='ink';
  IF ink_parent IS NULL THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='请先执行499油墨管理菜单迁移';
  END IF;

  -- 1) 油墨管理下的「配方库」独立子菜单（排序 15，位于油墨原料/色号与油墨调配附近）
  INSERT INTO sys_menu(menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,ancestors,route_name,requires_auth,sort,create_by,create_time,remark)
  SELECT '配方库',ink_parent,15,'formula','views/ink/formula/index.vue','1','0','C','0','0','ink:view','Notebook',CONCAT('0,',ink_parent),'InkFormula','1',15,'ink-formula',NOW(),'dev-20261216-018：油墨标准配方库'
  WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE parent_id=ink_parent AND path='formula' AND menu_type='C');
  SELECT menu_id INTO m_formula FROM sys_menu WHERE parent_id=ink_parent AND path='formula' ORDER BY menu_id LIMIT 1;

  -- 2) 按钮权限点：配方维护（新建/编辑/启停/删除）ink:edit
  INSERT INTO sys_menu(menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,ancestors,route_name,requires_auth,sort,create_by,create_time,remark)
  SELECT '配方维护',m_formula,1,NULL,NULL,'1','0','F','1','0','ink:edit',NULL,CONCAT('0,',ink_parent,',',m_formula),NULL,'1',0,'ink-formula',NOW(),'dev-20261216-018：油墨标准配方新增/修改/启停/删除'
  WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE parent_id=m_formula AND perms='ink:edit');
  SELECT menu_id INTO b_edit FROM sys_menu WHERE parent_id=m_formula AND perms='ink:edit' ORDER BY menu_id LIMIT 1;

  -- 3) 角色补授：配方库菜单按现有 ink:view 角色；配方维护按钮按现有 ink:edit 角色。
  INSERT INTO sys_role_menu(role_id,menu_id)
  SELECT DISTINCT rm.role_id,m_formula
  FROM sys_role_menu rm
  JOIN sys_menu src ON src.menu_id=rm.menu_id AND src.perms='ink:view'
  WHERE NOT EXISTS (SELECT 1 FROM sys_role_menu existing WHERE existing.role_id=rm.role_id AND existing.menu_id=m_formula);

  INSERT INTO sys_role_menu(role_id,menu_id)
  SELECT DISTINCT rm.role_id,b_edit
  FROM sys_role_menu rm
  JOIN sys_menu src ON src.menu_id=rm.menu_id AND src.perms='ink:edit'
  WHERE NOT EXISTS (SELECT 1 FROM sys_role_menu existing WHERE existing.role_id=rm.role_id AND existing.menu_id=b_edit);
END$$
DELIMITER ;
CALL jjx_ink_formula_529();
DROP PROCEDURE jjx_ink_formula_529;
