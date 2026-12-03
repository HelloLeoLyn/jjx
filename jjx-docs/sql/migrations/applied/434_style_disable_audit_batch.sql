-- dev-20261202-017：停用影响处置审计批次关联（Owner已选A）。
-- 编号依据：2026-12-03目标库ops.schema.applied最大433，目录最大433。
-- 仅新增可空列及非唯一索引；不回填/修改历史履历，保留request_id唯一幂等键。
-- 通过scripts/db-migrate.sh执行；执行前由Owner手工全库备份（排除hr_employee）。
SET @ddl = IF(
  EXISTS(SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE()
    AND TABLE_NAME='engineering_resource_maintenance' AND COLUMN_NAME='batch_request_id'),
  'SELECT ''batch_request_id already exists''',
  'ALTER TABLE engineering_resource_maintenance ADD COLUMN batch_request_id VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL COMMENT ''同次影响处置批次号（多条履历共用）'' AFTER request_hash');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
SET @ddl = IF(
  EXISTS(SELECT 1 FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE()
    AND TABLE_NAME='engineering_resource_maintenance' AND INDEX_NAME='idx_maintenance_batch'),
  'SELECT ''idx_maintenance_batch already exists''',
  'ALTER TABLE engineering_resource_maintenance ADD INDEX idx_maintenance_batch(batch_request_id,resource_type,resource_id)');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
