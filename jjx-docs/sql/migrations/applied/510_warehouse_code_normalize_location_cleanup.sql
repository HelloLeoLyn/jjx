-- dev-20261213-018：测试库位清理 + 7 个仓库编码/名称/类型归一
-- risk: high（批量 DELETE + 批量 UPDATE）；执行前须有表级 guard 备份
--        jjx-docs/sql/backups/inventory_location_cleanup_YYYYMMDD-HHmm.sql（inventory_warehouse + inventory_storage_location）
-- 范围：inventory_warehouse 7 行改 warehouse_code/warehouse_name/warehouse_type；
--       inventory_storage_location 仅删 warehouse_id IN (1,2,4)，油墨仓(3)、刀模仓(5)、菲林仓(6)、网版仓(7) 一行不动
--       （保留 019 在制的 INK-A1-01）。不建旧库位映射表，现场按标准重建库位（用户 2026-12-13 口径）。
-- 不动流水/单据/物料/供应商；幂等：UPDATE 按 warehouse_id 定行，DELETE 重复执行为 0 行。
SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

-- 仓库主数据归一：仓库用途码见 508 已回填的 code_prefix（F/R/K/S/D/M/W）
UPDATE inventory_warehouse SET warehouse_code='WH-FG',   warehouse_name='成品仓',   warehouse_type='finished' WHERE warehouse_id=1;
UPDATE inventory_warehouse SET warehouse_code='WH-RAW',  warehouse_name='原料仓',   warehouse_type='raw'      WHERE warehouse_id=2;
UPDATE inventory_warehouse SET warehouse_code='WH-INK',  warehouse_name='油墨仓',   warehouse_type='raw'      WHERE warehouse_id=3;
UPDATE inventory_warehouse SET warehouse_code='WH-SEMI', warehouse_name='半成品仓', warehouse_type='semi'     WHERE warehouse_id=4;
UPDATE inventory_warehouse SET warehouse_code='WH-DIE',  warehouse_name='刀模仓',   warehouse_type='tool'     WHERE warehouse_id=5;
UPDATE inventory_warehouse SET warehouse_code='WH-FLM',  warehouse_name='菲林仓',   warehouse_type='tool'     WHERE warehouse_id=6;
UPDATE inventory_warehouse SET warehouse_code='WH-SCR',  warehouse_name='网版仓',   warehouse_type='tool'     WHERE warehouse_id=7;

-- 删除成品仓/原料仓/半成品仓下的测试库位（本次 106 行）。油墨仓与其他仓严禁触碰。
-- 执行前后均核对 11 张引用表 location_id 相关列无指向待删行（inventory_stock / inventory_stock_item /
-- inventory_inbound_item / inventory_inbound_order / inventory_outbound_item / inventory_stocktake_item /
-- inventory_transaction / inventory_transfer_item / inventory_transfer_order / ink_location / ink_location_move）。
DELETE FROM inventory_storage_location WHERE warehouse_id IN (1,2,4);
