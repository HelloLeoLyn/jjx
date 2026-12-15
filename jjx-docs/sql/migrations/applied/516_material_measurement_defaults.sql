-- dev-20261215-007：按品类补计量默认策略，仅补缺失配置，不修改物料档案或已有自定义策略。
-- 面积类按模板实物单位选择现有公式；混合形态、其他、半成品、成品不推断默认策略。
START TRANSACTION;
UPDATE inventory_attribute_template
SET attribute_schema = JSON_SET(attribute_schema, '$.measurement_defaults', JSON_OBJECT(
    'physicalUnit', JSON_UNQUOTE(JSON_EXTRACT(attribute_schema, '$.default_unit')),
    'priceUnit', '㎡',
    'mode', CASE JSON_UNQUOTE(JSON_EXTRACT(attribute_schema, '$.default_unit'))
        WHEN 'PCS' THEN 'PIECE_AREA' WHEN 'SHEET' THEN 'PIECE_AREA'
        WHEN 'ROLL' THEN 'ROLL_AREA' WHEN 'M' THEN 'LENGTH_AREA' WHEN '㎡' THEN 'SAME' END)),
    update_by = 'dev-20261215-007', update_time = CURRENT_TIMESTAMP
WHERE category_id IN (SELECT category_id FROM inventory_material_category WHERE category_code IN (
    'RAW_BASE_PC','RAW_BASE_PET','RAW_BASE_PVC','RAW_BASE_PMMA','RAW_AUX_PROTECT',
    'RAW_AUX_TAPE','RAW_AUX_FOIL','RAW_AUX_OPTICAL','RAW_AUX_RELEASE_FILM','RAW_AUX_RELEASE_PAPER'))
  AND JSON_UNQUOTE(JSON_EXTRACT(attribute_schema, '$.default_unit')) IN ('PCS','SHEET','ROLL','M','㎡')
  AND (JSON_EXTRACT(attribute_schema, '$.measurement_defaults') IS NULL
       OR JSON_TYPE(JSON_EXTRACT(attribute_schema, '$.measurement_defaults')) = 'NULL');

-- 已明确的电子元件子类按件计价；“其他”子类继续人工确认。
UPDATE inventory_attribute_template
SET attribute_schema = JSON_SET(attribute_schema, '$.measurement_defaults', JSON_OBJECT(
    'physicalUnit', JSON_UNQUOTE(JSON_EXTRACT(attribute_schema, '$.default_unit')),
    'priceUnit', JSON_UNQUOTE(JSON_EXTRACT(attribute_schema, '$.default_unit')), 'mode', 'SAME')),
    update_by = 'dev-20261215-007', update_time = CURRENT_TIMESTAMP
WHERE category_id IN (SELECT category_id FROM inventory_material_category WHERE category_code IN (
    'RAW_AUX_ELECTRONIC_LED','RAW_AUX_ELECTRONIC_PIN','RAW_AUX_ELECTRONIC_HOUSING',
    'RAW_AUX_ELECTRONIC_CONNECTOR','RAW_AUX_ELECTRONIC_RESISTOR','RAW_AUX_ELECTRONIC_CAPACITOR',
    'RAW_AUX_ELECTRONIC_DIODE','RAW_AUX_ELECTRONIC_SPRING','RAW_AUX_ELECTRONIC_HARDWARE'))
  AND JSON_UNQUOTE(JSON_EXTRACT(attribute_schema, '$.default_unit')) IN ('PCS','SHEET','SET','PIN')
  AND (JSON_EXTRACT(attribute_schema, '$.measurement_defaults') IS NULL
       OR JSON_TYPE(JSON_EXTRACT(attribute_schema, '$.measurement_defaults')) = 'NULL');

UPDATE inventory_attribute_template
SET attribute_schema = JSON_SET(attribute_schema, '$.measurement_defaults', JSON_OBJECT(
    'physicalUnit', 'KG', 'priceUnit', 'KG', 'mode', 'SAME')),
    update_by = 'dev-20261215-007', update_time = CURRENT_TIMESTAMP
WHERE category_id IN (SELECT category_id FROM inventory_material_category WHERE category_code = 'RAW_INK')
  AND JSON_UNQUOTE(JSON_EXTRACT(attribute_schema, '$.default_unit')) = 'KG'
  AND (JSON_EXTRACT(attribute_schema, '$.measurement_defaults') IS NULL
       OR JSON_TYPE(JSON_EXTRACT(attribute_schema, '$.measurement_defaults')) = 'NULL');
COMMIT;
