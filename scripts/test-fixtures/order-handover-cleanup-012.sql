-- 012 清理脚本（仅 dev 库；验证结束后由 Owner 手工执行，不自动跑）
-- 原则：先停用账号；测试订单若已产生确认书/回签/工程任务，优先用业务取消，不物理删除事实。
SET NAMES utf8mb4;

-- 1) 停用测试账号（status=1 禁用；如需彻底删除，确认无登录日志后再删）
UPDATE sys_user SET status=1, update_by='lead', update_time=NOW()
WHERE user_name IN ('qa_sales','qa_audit','qa_eng','qa_mgr','qa_receipt','qa_none','qa_waive');
DELETE ur FROM sys_user_role ur JOIN sys_user u ON u.user_id=ur.user_id
WHERE u.user_name IN ('qa_sales','qa_audit','qa_eng','qa_mgr','qa_receipt','qa_none','qa_waive');

-- 2) 删除测试角色（仅 TEST-QA-WAIVE，且无用户绑定）
DELETE rm FROM sys_role_menu rm JOIN sys_role r ON r.role_id=rm.role_id WHERE r.role_key='TEST-QA-WAIVE';
DELETE FROM sys_role WHERE role_key='TEST-QA-WAIVE';

-- 3) 清理 TEST-V1 规范（先把测试订单的绑定清空，避免悬挂）
SET @spec_id := (SELECT id FROM product_work_spec_version WHERE product_id=1 AND version_no='TEST-V1' AND deleted=0 LIMIT 1);
UPDATE sales_order_product SET work_spec_version_id=NULL WHERE work_spec_version_id=@spec_id;
DELETE FROM product_work_spec_item WHERE spec_version_id=@spec_id;
DELETE FROM product_work_spec_version WHERE id=@spec_id AND version_no='TEST-V1';

-- 4) 测试订单：仅当没有确认书/回签/工程任务时物理删除；否则保留并走业务取消
-- 先检查：
SELECT o.order_no,
       (SELECT COUNT(*) FROM sales_order_confirmation c WHERE c.order_id=o.order_id) AS confirmations,
       (SELECT COUNT(*) FROM sales_order_confirmation_document d WHERE d.order_id=o.order_id) AS documents,
       (SELECT COUNT(*) FROM sales_order_customer_receipt r WHERE r.order_id=o.order_id) AS receipts,
       (SELECT COUNT(*) FROM engineering_work_item w WHERE w.order_id=o.order_id) AS work_items
FROM sales_order o WHERE o.order_no LIKE 'TEST-%' ORDER BY o.order_no;

-- 如果上面四项全为 0，执行删除；任一项非 0 时停止，改用页面取消/撤回。
DELETE p FROM sales_order_product p JOIN sales_order o ON o.order_id=p.order_id WHERE o.order_no LIKE 'TEST-%';
DELETE FROM sales_order WHERE order_no LIKE 'TEST-%';
