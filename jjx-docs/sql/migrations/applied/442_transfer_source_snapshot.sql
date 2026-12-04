-- dev-20261119-005：普通移库按源库存行过账，冻结出库来源。
-- risk: high
-- Owner已允许字段与唯一键调整；无新表，不改历史流水或数量。
-- lineage_key 只区分普通移库的根库存来源；旧行空串保持原索引语义。
-- 出库快照是出库时事实，不是第二份余额；由源库存行+来源lot冻结，不回填旧单。
SET @ddl = IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='inventory_transfer_item' AND COLUMN_NAME='source_stock_item_id')=0,
 'ALTER TABLE inventory_transfer_item ADD COLUMN source_stock_item_id BIGINT NULL COMMENT ''所选源库存行，旧单不猜测来源'', ADD COLUMN outbound_snapshot JSON NULL COMMENT ''出库来源事实快照'', ADD INDEX idx_transfer_source_stock(source_stock_item_id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
SET @ddl = IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='inventory_stock_item' AND COLUMN_NAME='lineage_key')=0,
 'ALTER TABLE inventory_stock_item ADD COLUMN lineage_key VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '''' COMMENT ''移库根来源分隔键，历史行空串''', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
-- 仅替换唯一索引，保留物品/仓库/位置/批次/卷维度，并允许不同来源独立存放；不删除记录。
SET @ddl = IF((SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='inventory_stock_item' AND INDEX_NAME='uk_item_position_batch_roll' AND COLUMN_NAME='lineage_key')=0,
 'ALTER TABLE inventory_stock_item DROP INDEX uk_item_position_batch_roll, ADD UNIQUE INDEX uk_item_position_batch_roll(inventory_item_id,warehouse_id,location_id,batch_no,roll_scope,lineage_key)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
