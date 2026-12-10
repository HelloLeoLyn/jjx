-- 484: 图片新规则新增类型补来源配置（product/work_spec）
-- 任务码：dev-20261211-001
-- 482 新建的类型没有 sys_attachment_type_source 行，保存草稿会报“资料类型必须配置parent及sources”。

INSERT INTO sys_attachment_type_source (type_id, source_code)
SELECT t.type_id, s.code
FROM sys_attachment_type t
JOIN (SELECT 'product' AS code UNION ALL SELECT 'work_spec') s
WHERE t.deleted=0 AND t.parent_id=3
  AND t.type_code IN (
    'PRODUCT_COLOR_IMAGE','REVERSE_VIEW_PANEL','DESIGN_VIEW_PANEL','REVERSE_VIEW_UP_LINE','DESIGN_VIEW_UP_LINE',
    'REVERSE_VIEW_DOWN_LINE','DESIGN_VIEW_DOWN_LINE','DIE_DESIGN_FRONT_EDGE','DIE_DESIGN_FRONT_BACK',
    'DIE_DESIGN_REAR_EDGE','DIE_DESIGN_REAR_BACK','DIE_DESIGN_FINISHED','DIE_DESIGN_EMBOSS'
  )
  AND NOT EXISTS (
    SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code=s.code
  );
