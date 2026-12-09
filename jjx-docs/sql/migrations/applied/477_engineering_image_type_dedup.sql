-- 工程图片类型去重（任务 dev-20261209-035）。
-- 现象：作业规范“正视图 / 爆炸图”引用挂在 12-04 人工新增的同名类型
--       ENGINEERING_DOC_DOWNLINE(正视图) / ENGINEERING_DOC_EXPL(爆炸图) 上，
--       缺图校验只认 12-08 迁移 454 新建的 FRONT_VIEW / EXPLODED_VIEW，页面误报“必需图片缺失：正视图”。
-- 处理：1) 历史引用改挂标准编码；2) 旧类型 hidden=1（保留名称解析，历史引用仍显示原名，不再出现在上传/筛选下拉）。
-- 幂等：重复执行不再产生变化。

UPDATE sys_attachment_ref
   SET document_type = 'FRONT_VIEW', update_time = NOW()
 WHERE document_type = 'ENGINEERING_DOC_DOWNLINE' AND deleted = 0;

UPDATE sys_attachment_ref
   SET document_type = 'EXPLODED_VIEW', update_time = NOW()
 WHERE document_type = 'ENGINEERING_DOC_EXPL' AND deleted = 0;

UPDATE sys_attachment_type
   SET hidden = 1, update_time = NOW()
 WHERE type_code IN ('ENGINEERING_DOC_DOWNLINE', 'ENGINEERING_DOC_EXPL')
   AND deleted = 0
   AND hidden = 0;
