-- 油墨调配补产品关联与调配来源（任务码 dev-20261203-005）
-- 114A：机种改产品关联，machine_type 仍在 content_json 作打印快照；
-- 115A：来源三类 PRODUCTION_ORDER / WORK_SPEC / MANUAL，配 source_id + source_no 快照 + 可选 source_process。
ALTER TABLE ink_batch
  ADD COLUMN product_id BIGINT NULL COMMENT '产品ID（机种来源）' AFTER color_no,
  ADD COLUMN source_type VARCHAR(24) NULL COMMENT '来源类型：PRODUCTION_ORDER/WORK_SPEC/MANUAL' AFTER product_id,
  ADD COLUMN source_id BIGINT NULL COMMENT '来源单据ID' AFTER source_type,
  ADD COLUMN source_no VARCHAR(64) NULL COMMENT '来源单据号快照' AFTER source_id,
  ADD COLUMN source_process VARCHAR(200) NULL COMMENT '来源印刷步骤' AFTER source_no,
  ADD KEY idx_ink_batch_product (product_id),
  ADD KEY idx_ink_batch_source (source_type, source_id);

SELECT COUNT(*) AS batches FROM ink_batch;
