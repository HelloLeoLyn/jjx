-- dev-20261213-016：库位标准建位受控（区/架/层/格 + 临时位）
-- risk: low；仅新增 inventory_warehouse.code_prefix 列并为现有 7 个仓库回填，不改库位/库存/流水。
-- 口径：仓库码 WH-用途码（WH-FG/WH-RAW/WH-INK/WH-SEMI/WH-DIE/WH-FLM/WH-SCR）；
--       code_prefix F成品/R原料/K油墨/S半成品/D刀模/M菲林/W网版，库位标准码首字母取此列。
-- 库位清理与仓库正式改码见 dev-20261213-018（本文件只给前置列与回填）。
SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

ALTER TABLE inventory_warehouse
  ADD COLUMN code_prefix CHAR(1) NULL COMMENT '库位编码用途前缀：F成品/R原料/K油墨/S半成品/D刀模/M菲林/W网版'
  AFTER warehouse_type;

UPDATE inventory_warehouse SET code_prefix='F' WHERE warehouse_code='WH01'   AND code_prefix IS NULL;
UPDATE inventory_warehouse SET code_prefix='R' WHERE warehouse_code='WH02'   AND code_prefix IS NULL;
UPDATE inventory_warehouse SET code_prefix='K' WHERE warehouse_code='WH-INK' AND code_prefix IS NULL;
UPDATE inventory_warehouse SET code_prefix='S' WHERE warehouse_code='WH03'   AND code_prefix IS NULL;
UPDATE inventory_warehouse SET code_prefix='D' WHERE warehouse_code='WH-DM'  AND code_prefix IS NULL;
UPDATE inventory_warehouse SET code_prefix='M' WHERE warehouse_code='WH-FL'  AND code_prefix IS NULL;
UPDATE inventory_warehouse SET code_prefix='W' WHERE warehouse_code='WH-W'   AND code_prefix IS NULL;
