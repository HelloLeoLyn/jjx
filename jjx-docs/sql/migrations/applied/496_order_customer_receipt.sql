-- dev-20261212-018：客户回签只追加，精确绑定一版冻结确认书及其回签件。
-- 新表准入：回签具有独立的客户确认人/时间/方式/附件证据与审计生命周期，不能写回不可覆盖的确认书快照。
-- 写模型按订单锁串行，读模型单表查询；订单状态只在回签事务内由已审核转已确认。
SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS sales_order_customer_receipt (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  order_id BIGINT NOT NULL,
  document_id BIGINT NOT NULL,
  document_version_no INT NOT NULL,
  confirm_method VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
  confirmed_by VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
  confirmed_at DATETIME(3) NOT NULL,
  remark VARCHAR(1000) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  attachment_id BIGINT NOT NULL,
  attachment_sha256 CHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
  create_by VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
  create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  UNIQUE KEY uk_customer_receipt_document(document_id),
  KEY idx_customer_receipt_order(order_id,id),
  KEY idx_customer_receipt_attachment(attachment_id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci
  COMMENT='订单确认书版本的客户回签事实，只追加不覆盖';

INSERT INTO sys_menu
  (menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,
   visible,status,perms,icon,ancestors,requires_auth,sort,create_by,create_time,update_by,update_time,remark)
SELECT '查看客户回签',16,13,NULL,NULL,'1','0','F','1','0',
       'sales:order:confirmation:receipt:view',NULL,'0,13,16','1',0,'Codex',NOW(),'Codex',NOW(),
       'dev-20261212-018：查看按确认书版本归档的客户回签'
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms='sales:order:confirmation:receipt:view');

INSERT INTO sys_menu
  (menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,
   visible,status,perms,icon,ancestors,requires_auth,sort,create_by,create_time,update_by,update_time,remark)
SELECT '登记客户回签',16,14,NULL,NULL,'1','0','F','1','0',
       'sales:order:confirmation:receipt:edit',NULL,'0,13,16','1',0,'Codex',NOW(),'Codex',NOW(),
       'dev-20261212-018：回签版本、凭证与状态转换的事务入口'
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms='sales:order:confirmation:receipt:edit');

INSERT INTO sys_role_menu (role_id,menu_id)
SELECT r.role_id,m.menu_id FROM sys_role r JOIN sys_menu m
  ON m.perms IN ('sales:order:confirmation:receipt:view','sales:order:confirmation:receipt:edit')
WHERE (r.role_key IN ('sales:all','sales:ops')
       OR (r.role_key='sales:review' AND m.perms='sales:order:confirmation:receipt:view'))
  AND NOT EXISTS (SELECT 1 FROM sys_role_menu rm WHERE rm.role_id=r.role_id AND rm.menu_id=m.menu_id);
