-- 样式补油墨物料关联（任务码 dev-20261202-018）
-- 口径：油墨列复用 InkInput，允许选择油墨物料或手工录入；选物料时落 ink_material_id，手工录入时该列为空。
ALTER TABLE style
  ADD COLUMN ink_material_id BIGINT NULL COMMENT '油墨物料ID（inventory_material，手工录入时为空）' AFTER ink_no;

SELECT (SELECT COUNT(*) FROM style WHERE ink_material_id IS NOT NULL) AS with_ink_material;
