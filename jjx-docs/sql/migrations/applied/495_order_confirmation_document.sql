-- dev-20261212-017：确认书版本只追加；订单行锁串行生成版本号，打印仅读冻结快照。
-- 新表准入：确认书有独立版本生命周期、客户回签（018）需精确引用版本、不可覆盖历史。
-- 订单、明细、规范版本和图片ID/哈希均在 snapshot_json 冻结；不回填旧打印记录。
SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE TABLE IF NOT EXISTS sales_order_confirmation_document (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  order_id BIGINT NOT NULL,
  version_no INT NOT NULL,
  snapshot_json JSON NOT NULL,
  sha256 CHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
  create_by VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
  create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  UNIQUE KEY uk_confirmation_document_version(order_id,version_no),
  KEY idx_confirmation_document_order(order_id,id),
  CONSTRAINT ck_confirmation_document_version CHECK(version_no>0)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci
  COMMENT='销售订单确认书不可覆盖的冻结版本';
