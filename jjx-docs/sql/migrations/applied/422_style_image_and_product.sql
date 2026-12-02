-- 样式增强：图片与主要适用产品（任务码 dev-20261202-013）
-- 需求：新增样式可上传样式图片、可关联菲林（走 film_style_rel，多对多）、可选择产品。
-- 只加列，不改旧列；product 仅建索引，不加外键（与既有资源-产品关系口径一致）。

ALTER TABLE style
  ADD COLUMN image_file_id BIGINT NULL COMMENT '样式图片附件ID' AFTER name,
  ADD COLUMN product_id BIGINT NULL COMMENT '主要适用产品ID（product.product_id）' AFTER image_file_id,
  ADD KEY idx_style_product (product_id);

SELECT (SELECT COUNT(*) FROM style) styles;
