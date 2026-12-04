-- 448_engineering_type_cleanup.sql
-- 任务：dev-20261204-004
-- 目的：工程图集/图片库的类型收敛——文档类与已合并类型加 hidden 标记，仅从选择列表隐藏，字典项保留给历史数据。
-- 不改表结构、不迁移旧数据（用户明确旧数据不理）。
-- risk: low
UPDATE sys_dict_item
SET ext_data = JSON_SET(COALESCE(ext_data, JSON_OBJECT()), '$.hidden', true)
WHERE dict_code='attachment_document_type'
  AND item_key IN (
    'BOM','PROCESS_ROUTE','WORK_INSTRUCTION','DIE_CUTTING_PARAMETER',
    'PRINTING_PROCESS','INK_MIXING_RECORD','OUTLINE_DRAWING','DIE_PARAMETER_DRAWING','COLOR_CHECK'
  )
  AND deleted=0;
