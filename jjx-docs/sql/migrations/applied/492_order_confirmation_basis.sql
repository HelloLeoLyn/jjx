-- dev-20261212-014：订单确认子流程事实记录，不改变sales_order.order_status。
-- 新表准入：独立确认生命周期、被工程任务/确认书引用、明细1:N版本及库级索引、审计历史无法复用订单当前字段。
-- 不回填历史确认，不能把标准确认图或已审核订单推断成客户确认。
-- 幂等：仅CREATE IF NOT EXISTS；回滚须确认没有新确认业务后另出迁移，不自动删除。
SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE TABLE IF NOT EXISTS sales_order_confirmation (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  order_id BIGINT NOT NULL,
  order_item_id BIGINT NOT NULL,
  customer_id BIGINT NOT NULL,
  product_id BIGINT NOT NULL,
  stage VARCHAR(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
  record_json JSON NOT NULL COMMENT '不可覆盖的工程基准、结论、图片版本、操作人及审批快照',
  image_attachment_id BIGINT GENERATED ALWAYS AS
    (CAST(NULLIF(JSON_UNQUOTE(JSON_EXTRACT(record_json,'$.image.attachmentId')), 'null') AS UNSIGNED)) STORED,
  create_by VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
  create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  KEY idx_confirmation_item(order_id,order_item_id,id),
  KEY idx_confirmation_history(customer_id,product_id,stage,id),
  KEY idx_confirmation_image(image_attachment_id),
  CONSTRAINT chk_confirmation_stage CHECK (stage IN ('DECIDED','IMAGE_READY','CUSTOMER_CONFIRMED'))
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci
  COMMENT='订单明细确认子流程版本记录（只增不改）';
