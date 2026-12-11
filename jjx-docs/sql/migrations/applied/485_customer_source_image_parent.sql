-- 客供资料图改挂客户资料一级分类（任务码 dev-20261211-008）。
-- 背景：454 把它建在工程技术资料下；客供资料页签按 CUSTOMER_DOC 过滤上传类型，
-- 导致页签里选不到「客供资料图」，必填红点无法消除。
-- 只改父级与排序，必填等级/打印模块/组号保持不变；历史附件不受影响。
UPDATE sys_attachment_type t
  JOIN sys_attachment_type p
    ON p.type_code='CUSTOMER_DOC' AND p.parent_id IS NULL AND p.deleted=0
   SET t.parent_id = p.type_id,
       t.sort_order = 7,
       t.update_by = 'migration-485'
 WHERE t.type_code='CUSTOMER_SOURCE_IMAGE'
   AND t.deleted=0
   AND t.parent_id <> p.type_id;
