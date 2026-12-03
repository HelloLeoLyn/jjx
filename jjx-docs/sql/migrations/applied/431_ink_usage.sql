-- 工单用墨记录（任务码 dev-20261203-009）
-- 一次登记 = 某工单用掉某罐多少克；登记时同事务扣减 ink_batch.remaining_grams，降到 0 置 EXHAUSTED。
-- 只增不改：本期不提供修改/删除入口，错误订正留待红冲（后续）。
CREATE TABLE ink_usage (
  usage_id BIGINT NOT NULL AUTO_INCREMENT,
  request_id VARCHAR(64) NOT NULL COMMENT '客户端幂等键',
  batch_id BIGINT NOT NULL COMMENT '油墨罐',
  order_id BIGINT NOT NULL COMMENT '生产工单',
  order_no VARCHAR(50) NULL COMMENT '工单号快照',
  tank_no VARCHAR(64) NOT NULL COMMENT '罐号快照',
  color_no VARCHAR(100) NOT NULL COMMENT '色号快照',
  grams DECIMAL(15,3) NOT NULL COMMENT '本次用量(g)',
  used_by VARCHAR(64) NOT NULL,
  used_at DATETIME(3) NOT NULL,
  remark VARCHAR(300) NULL,
  create_time DATETIME(3) NOT NULL,
  PRIMARY KEY(usage_id),
  UNIQUE KEY uk_ink_usage_request(request_id),
  KEY idx_ink_usage_order(order_id,usage_id),
  KEY idx_ink_usage_batch(batch_id,usage_id),
  CONSTRAINT fk_ink_usage_batch FOREIGN KEY(batch_id) REFERENCES ink_batch(batch_id),
  CONSTRAINT ck_ink_usage_grams CHECK(grams>0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='工单用墨记录（只增不改，扣减同事务）';
