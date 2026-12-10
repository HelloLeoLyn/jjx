-- 工程图集新增印刷分组图类型：印刷主图·面板/上线/下线、正视图·面板/上线/下线。
-- 任务：dev-20261210-017。
-- 仅增加幂等字典项，不改进必填清单；纸面分区与取图逻辑由后续任务接入。
INSERT INTO sys_attachment_type
    (parent_id, type_code, type_name, sort_order, is_active, hidden, remark, create_by, update_by)
SELECT p.type_id, t.type_code, t.type_name, t.sort_order, 1, 0,
       '印刷规范分组图', 'migration-480', 'migration-480'
FROM sys_attachment_type p
JOIN (
    SELECT 'PRINT_MAIN_PANEL' AS type_code, '印刷主图·面板' AS type_name, 41 AS sort_order
    UNION ALL SELECT 'PRINT_MAIN_UP_LINE', '印刷主图·上线', 42
    UNION ALL SELECT 'PRINT_MAIN_DOWN_LINE', '印刷主图·下线', 43
    UNION ALL SELECT 'FRONT_VIEW_PANEL', '正视图·面板', 44
    UNION ALL SELECT 'FRONT_VIEW_UP_LINE', '正视图·上线', 45
    UNION ALL SELECT 'FRONT_VIEW_DOWN_LINE', '正视图·下线', 46
) t
WHERE p.type_code='ENGINEERING_DOC' AND p.parent_id IS NULL AND p.deleted=0
  AND NOT EXISTS (SELECT 1 FROM sys_attachment_type existing WHERE existing.type_code=t.type_code);

INSERT INTO sys_attachment_type_source (type_id, source_code, create_time)
SELECT t.type_id, s.source_code, NOW()
FROM sys_attachment_type t
JOIN (SELECT 'work_spec' AS source_code UNION ALL SELECT 'product') s
WHERE t.type_code IN ('PRINT_MAIN_PANEL','PRINT_MAIN_UP_LINE','PRINT_MAIN_DOWN_LINE',
                      'FRONT_VIEW_PANEL','FRONT_VIEW_UP_LINE','FRONT_VIEW_DOWN_LINE') AND t.deleted=0
  AND NOT EXISTS (
      SELECT 1 FROM sys_attachment_type_source existing
      WHERE existing.type_id=t.type_id AND existing.source_code=s.source_code
  );
