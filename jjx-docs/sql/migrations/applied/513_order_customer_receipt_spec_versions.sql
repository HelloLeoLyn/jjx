-- dev-20261215-002：客户回签不再要求确认书版本 documentId/versionNo；
-- 回签记录新增确认时各产品作业规范版本快照，供生成生产计划时做版本一致性比对。
ALTER TABLE `sales_order_customer_receipt`
  MODIFY COLUMN `document_id` bigint NULL COMMENT '历史确认书版本ID（新流程不再使用）',
  MODIFY COLUMN `document_version_no` int NULL COMMENT '历史确认书版本号（新流程不再使用）',
  ADD COLUMN `confirmed_spec_versions` json NULL COMMENT '确认时各明细/产品作业规范版本快照' AFTER `document_version_no`;
