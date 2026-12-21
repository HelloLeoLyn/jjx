-- dev-20261217-002. Write only; Owner backup/authorization required before execution.
SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='sales_sample_round' AND column_name='plan_source_json'), 'SELECT 1', 'ALTER TABLE sales_sample_round ADD COLUMN plan_source_json JSON NULL COMMENT ''Imported sources and BOM die snapshots''');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='sales_sample_process' AND column_name='die_binding_json'), 'SELECT 1', 'ALTER TABLE sales_sample_process ADD COLUMN die_binding_json JSON NULL COMMENT ''Planned die reference''');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
