-- 新模型阶段二·骨架片：工程侧绑定位（任务码 dev-20261202-005）
-- 只加列与索引/外键，不改、不删任何旧列，不迁移数据，不改变任何现有读取逻辑。
-- 用途：为「工程侧从图案版本改绑 档案 + 样式集合」预留写入位；旧行为不变。
-- 注：迁移号跳过 417（该号已被 other session 的 417_engineering_die_usage.sql 占用且未执行）。

ALTER TABLE engineering_routing_item
  ADD COLUMN film_id BIGINT NULL COMMENT '新模型档案ID（阶段二绑定位；旧列 artwork_version_id 保留）' AFTER artwork_version_id,
  ADD COLUMN film_style_json JSON NULL COMMENT '该印刷行的样式集合快照（styleNo/参数）' AFTER film_id,
  ADD KEY idx_routing_item_film (film_id),
  ADD CONSTRAINT fk_routing_item_film FOREIGN KEY (film_id) REFERENCES film (film_id);

ALTER TABLE sales_sample_process
  ADD COLUMN film_id BIGINT NULL COMMENT '新模型档案ID（阶段二绑定位；旧列 artwork_version_id 保留）' AFTER artwork_version_id,
  ADD COLUMN film_style_json JSON NULL COMMENT '该打样行的样式集合快照（styleNo/参数）' AFTER film_id,
  ADD KEY idx_sample_process_film (film_id),
  ADD CONSTRAINT fk_sample_process_film FOREIGN KEY (film_id) REFERENCES film (film_id);

ALTER TABLE product_work_spec_item
  ADD COLUMN film_id BIGINT NULL COMMENT '新模型档案ID（阶段二绑定位，仅印刷行使用）' AFTER source_version_id,
  ADD COLUMN film_style_json JSON NULL COMMENT '该行样式集合快照（styleNo/参数）' AFTER film_id,
  ADD KEY idx_spec_item_film (film_id),
  ADD CONSTRAINT fk_spec_item_film FOREIGN KEY (film_id) REFERENCES film (film_id);

SELECT (SELECT COUNT(*) FROM engineering_routing_item WHERE film_id IS NOT NULL) AS routing_bound,
       (SELECT COUNT(*) FROM sales_sample_process WHERE film_id IS NOT NULL) AS sample_bound,
       (SELECT COUNT(*) FROM product_work_spec_item WHERE film_id IS NOT NULL) AS spec_bound;
