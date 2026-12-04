-- dev-20261204-003 复用工程资源关联表；不新建表，不清空刀模。
-- 通过 db-migrate.sh 执行；本次 schema 使用已核验的手工备份，刀模重建另在事务中执行。
DELIMITER $$
DROP PROCEDURE IF EXISTS jjx_die_model_438$$
CREATE PROCEDURE jjx_die_model_438()
BEGIN
 IF NOT EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='product' AND column_name='machine_model') THEN
  SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='前置437未执行';
 END IF;
 IF NOT EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='engineering_die' AND column_name='detail') THEN
  ALTER TABLE engineering_die ADD COLUMN detail VARCHAR(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL COMMENT '刀模祥情原文与刀模明细';
 END IF;
 IF NOT EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='engineering_resource_product_rel' AND column_name='machine_model') THEN
  ALTER TABLE engineering_resource_product_rel ADD COLUMN machine_model VARCHAR(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL COMMENT '机种号，可先于产品档案建立';
 END IF;
 ALTER TABLE engineering_resource_product_rel MODIFY COLUMN product_id BIGINT NULL;
 -- 保留原 product 唯一键，兼容其他资源按产品upsert；NULL product_id不妨碍机种多对多。
 IF NOT EXISTS(SELECT 1 FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='engineering_resource_product_rel' AND index_name='uk_resource_machine') THEN
  ALTER TABLE engineering_resource_product_rel ADD UNIQUE INDEX uk_resource_machine(resource_type,resource_id,machine_model);
 END IF;
 IF NOT EXISTS(SELECT 1 FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='engineering_resource_product_rel' AND index_name='idx_resource_machine') THEN
  ALTER TABLE engineering_resource_product_rel ADD INDEX idx_resource_machine(machine_model,resource_type,is_active);
 END IF;
END$$
CALL jjx_die_model_438()$$
DROP PROCEDURE jjx_die_model_438$$
DELIMITER ;
