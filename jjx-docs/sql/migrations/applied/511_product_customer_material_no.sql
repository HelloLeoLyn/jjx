-- dev-20261214-003：客户物料号的唯一维护来源为产品档案。
-- 订单行已有 customer_material_no 快照列；不回填历史订单，不涉及样品单。
-- 执行：scripts/db-migrate.sh 本文件 --yes --task dev-20261214-003 --backup <用户手工备份>
SET @column_exists = (
    SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'product' AND column_name = 'customer_material_no'
);
SET @ddl = IF(@column_exists = 0,
    'ALTER TABLE product ADD COLUMN customer_material_no VARCHAR(100) NULL COMMENT ''客户物料号（产品档案维护，订单行保存快照）'' AFTER product_name',
    'SELECT ''product.customer_material_no already exists'' AS migration_info');
PREPARE product_customer_material_no_ddl FROM @ddl;
EXECUTE product_customer_material_no_ddl;
DEALLOCATE PREPARE product_customer_material_no_ddl;
