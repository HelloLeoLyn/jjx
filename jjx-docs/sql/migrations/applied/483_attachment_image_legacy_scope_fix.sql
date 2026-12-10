-- 483: 修正 482 的历史类型标记范围
-- 任务码：dev-20261210-029
-- 482 曾把 ENGINEERING_DOC 下不在新图片规则里的类型全部标 legacy，
-- 会误伤组装图/线路图/工程图/菲林等仍在使用的资料类型。
-- 只保留真正被新规则取代的旧类型为历史。

UPDATE sys_attachment_type SET legacy=0
WHERE parent_id=3 AND deleted=0
  AND type_code NOT IN ('FRONT_VIEW','ENGINEERING_DOC_DOWNLINE','ENGINEERING_DOC_EXPL');

UPDATE sys_attachment_type SET legacy=1
WHERE parent_id=3 AND deleted=0
  AND type_code IN ('FRONT_VIEW','ENGINEERING_DOC_DOWNLINE','ENGINEERING_DOC_EXPL');
