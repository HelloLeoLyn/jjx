-- 工程图片新增正视图、爆炸图、客供资料图三种二级类型。
-- 任务：dev-20261206-001。
-- 仅增加幂等配置；结构图、刀模图、菲林样式图沿用现有类型。
INSERT INTO sys_attachment_type
    (parent_id, type_code, type_name, sort_order, is_active, hidden, remark, create_by, update_by)
SELECT p.type_id, t.type_code, t.type_name, t.sort_order, 1, 0,
       '产品作业规范工程图片', 'migration-454', 'migration-454'
FROM sys_attachment_type p
JOIN (
    SELECT 'FRONT_VIEW' AS type_code, '正视图' AS type_name, 38 AS sort_order
    UNION ALL SELECT 'EXPLODED_VIEW', '爆炸图', 39
    UNION ALL SELECT 'CUSTOMER_SOURCE_IMAGE', '客供资料图', 40
) t
WHERE p.type_code='ENGINEERING_DOC' AND p.parent_id IS NULL AND p.deleted=0
  AND NOT EXISTS (SELECT 1 FROM sys_attachment_type existing WHERE existing.type_code=t.type_code);

INSERT INTO sys_attachment_type_source (type_id, source_code, create_time)
SELECT t.type_id, s.source_code, NOW()
FROM sys_attachment_type t
JOIN (SELECT 'work_spec' AS source_code UNION ALL SELECT 'product') s
WHERE t.type_code IN ('FRONT_VIEW','EXPLODED_VIEW','CUSTOMER_SOURCE_IMAGE') AND t.deleted=0
  AND NOT EXISTS (
      SELECT 1 FROM sys_attachment_type_source existing
      WHERE existing.type_id=t.type_id AND existing.source_code=s.source_code
  );
