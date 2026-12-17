-- dev-20261217-012：物料档案颜色改多选（JSON 文本列表，最多5项）。
-- 只写文件，不执行；Owner 手工备份并授权后通过 db-migrate.sh 执行。
-- 颜色存字典标签 JSON 数组（如 ["红","黄绿"]）；不做旧组合拆分映射，旧单值/代码按字典转成单元素列表。
SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

-- 颜色列扩到 255，容纳最多 5 个标签的 JSON 数组。
SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='inventory_material' AND column_name='color'
    AND (character_maximum_length IS NULL OR character_maximum_length < 255)),
  'ALTER TABLE inventory_material MODIFY COLUMN color VARCHAR(255) NULL COMMENT ''颜色 JSON 文本列表（字典标签）''',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 旧单值/字典代码转为单元素 JSON 数组；不把旧组合标签拆成多个颜色。
UPDATE inventory_material SET color = NULL WHERE color IS NOT NULL AND TRIM(color) = '';

UPDATE inventory_material m
JOIN sys_dict_item d
  ON d.dict_code = 'color' AND d.tenant_id = 1 AND d.item_value = TRIM(m.color)
SET m.color = JSON_ARRAY(d.label)
WHERE m.color IS NOT NULL AND JSON_VALID(m.color) = 0;

UPDATE inventory_material
SET color = JSON_ARRAY(TRIM(color))
WHERE color IS NOT NULL AND JSON_VALID(color) = 0;

-- 品类配置：颜色是否允许多选；只新增一次，避免重跑覆盖用户后续开关。
SET @color_multi_exists = (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='inventory_material_category' AND column_name='color_multi');
SET @ddl = IF(@color_multi_exists = 0,
  'ALTER TABLE inventory_material_category ADD COLUMN color_multi CHAR(1) NOT NULL DEFAULT ''0'' COMMENT ''颜色允许多选：0否1是''',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 默认电子元件/辅料（含 LED）的末级品类开放多选；其他品类默认单选，可在品类配置里开启。
SET @seed = IF(@color_multi_exists = 0,
  'UPDATE inventory_material_category c LEFT JOIN (SELECT DISTINCT parent_id FROM inventory_material_category) p ON p.parent_id = c.category_id SET c.color_multi = ''1'' WHERE c.category_path LIKE ''%/RAW_AUX_ELECTRONIC/%'' AND p.parent_id IS NULL',
  'SELECT 1');
PREPARE stmt FROM @seed; EXECUTE stmt; DEALLOCATE PREPARE stmt;
