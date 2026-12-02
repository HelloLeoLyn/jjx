-- 任务码 dev-20261202-022；成品油墨调配主数据，不执行原料/成品库存扣账。
-- 罐号唯一；原料仅以 ink_batch_material 为当前真源；content_json 存说明与历史审计快照。
CREATE TABLE ink_batch (
  batch_id BIGINT NOT NULL AUTO_INCREMENT,
  tank_no VARCHAR(64) NOT NULL,
  color_no VARCHAR(100) NOT NULL,
  status VARCHAR(24) NOT NULL DEFAULT 'AVAILABLE',
  remaining_grams DECIMAL(15,3) NOT NULL,
  revision INT NOT NULL DEFAULT 1,
  content_json JSON NOT NULL,
  create_by VARCHAR(64) NOT NULL,
  update_by VARCHAR(64) NOT NULL,
  create_time DATETIME(3) NOT NULL,
  update_time DATETIME(3) NOT NULL,
  PRIMARY KEY (batch_id), UNIQUE KEY uk_ink_batch_tank (tank_no),
  KEY idx_ink_batch_color_available (color_no,status,remaining_grams),
  CONSTRAINT ck_ink_batch_status CHECK (status IN ('AVAILABLE','EXHAUSTED','VOID')),
  CONSTRAINT ck_ink_batch_remaining CHECK (remaining_grams>=0 AND (status<>'EXHAUSTED' OR remaining_grams=0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='成品油墨调配罐（不自动扣量）';

CREATE TABLE ink_batch_material (
  id BIGINT NOT NULL AUTO_INCREMENT,
  batch_id BIGINT NOT NULL,
  line_no INT NOT NULL,
  material_id BIGINT NULL,
  material_name VARCHAR(200) NOT NULL,
  weight_grams DECIMAL(15,3) NOT NULL,
  PRIMARY KEY(id), UNIQUE KEY uk_ink_batch_line(batch_id,line_no),
  KEY idx_ink_batch_material(material_id),
  CONSTRAINT fk_ink_batch_material FOREIGN KEY(batch_id) REFERENCES ink_batch(batch_id),
  CONSTRAINT ck_ink_batch_material_weight CHECK(weight_grams>0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='调配罐配方原料明细';

-- 菜单复用既有查看/编辑权限。ID由库生成，不挪动已有菜单与角色权限。
INSERT INTO sys_menu(menu_name,parent_id,order_num,path,component,menu_type,visible,status,perms,icon,create_by,create_time,ancestors)
SELECT '油墨调配',90,45,'ink-batch','views/engineering/ink-batch/index.vue','C','0','0','engineering:film:view','Brush','Codex',NOW(),'0,90'
WHERE NOT EXISTS(SELECT 1 FROM sys_menu WHERE parent_id=90 AND path='ink-batch');
INSERT INTO sys_role_menu(role_id,menu_id)
SELECT DISTINCT rm.role_id,(SELECT menu_id FROM sys_menu WHERE parent_id=90 AND path='ink-batch')
FROM sys_role_menu rm
WHERE rm.menu_id IN(SELECT menu_id FROM sys_menu WHERE perms='engineering:film:view' AND path<>'ink-batch')
AND rm.role_id NOT IN(SELECT role_id FROM sys_role_menu WHERE menu_id=(SELECT menu_id FROM sys_menu WHERE parent_id=90 AND path='ink-batch'));
