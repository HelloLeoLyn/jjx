-- 印刷主图由红色必填改为黄色警示（任务码 dev-20261211-013）。
-- 主图仍是工程图片上传项，有上传就排在该组图区第一张；缺了只提示，不阻断定版。
-- 编码以 2026-12-11 类型整理后的 ENG_* 为准（旧 PRINT_MAIN_* 已软删）。
UPDATE sys_attachment_type
   SET required_level='WARNING', update_by='migration-487'
 WHERE type_code IN ('ENG_PNL_PM','ENG_UPR_PM','ENG_LWR_PM')
   AND deleted=0
   AND required_level <> 'WARNING';
