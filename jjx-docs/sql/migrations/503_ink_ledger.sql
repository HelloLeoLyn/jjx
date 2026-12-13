-- dev-20261213-007：油墨按色号记账——ink_ledger 只增不改，结存=SUM(direction*grams)。
-- 说明：任务书原写「迁移 502」，但 502 已被订单交接（dev-20261213-003）占用并执行；
--       按 CONVENTIONS §3「NN=账本最大号与目录最大号的较大者+1」，本任务顺延为 503。
-- 只写文件，不执行。Owner 明确授权并手工备份（排除 hr_employee）后经 db-migrate.sh 执行。
--
-- 口径（与 CONVENTIONS §13 同思路，但油墨不并入 inventory_transaction）：
--   ① 色号结存 = SUM(direction*grams) GROUP BY color_no；罐结存 = SUM GROUP BY batch_id；
--   ② 流水是唯一真源，只增不改；纠错只走 REVERSE（红冲，引用原流水 reverse_of）；
--   ③ ink_batch.remaining_grams 是账本重算后的派生缓存，禁止绕过流水直接改；
--   ④ grams 恒为正，方向由 direction(+1/-1) 表达。
-- ink_batch 当前 0 条数据，不需要期初余额；若执行前发现已有数据，先停下人工确认，不要自造期初。
--
-- 幂等：建表 IF NOT EXISTS；不新增列/约束到既有表，可安全重复执行。
-- 回滚（手工；必须先在业务无流水时备份，禁止通过删/改流水回滚）：
--   DROP TABLE IF EXISTS ink_ledger;
--   ink_batch.remaining_grams 为派生缓存，回滚后按备份恢复或由历史流水重算，不得手工改数。
-- risk: low（只新建一张流水表，不动既有表结构）

SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS ink_ledger (
  ledger_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '流水主键，只增不改',
  batch_id BIGINT NOT NULL COMMENT '油墨罐/批次',
  color_no VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '色号（统一大写，来自色号档案）',
  direction TINYINT NOT NULL COMMENT '方向：+1入库 / -1出库',
  transaction_type VARCHAR(16) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'IN/OUT/WRITE_OFF/ADJUST/REVERSE',
  grams DECIMAL(15,3) NOT NULL COMMENT '流水克重，恒为正；方向看 direction',
  order_id BIGINT NULL COMMENT '工单领用来源工单',
  source_type VARCHAR(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL COMMENT '来源类型：PRODUCTION_ORDER/MANUAL 等',
  source_id BIGINT NULL COMMENT '来源单据ID',
  source_no VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL COMMENT '来源单据号快照',
  operator_id BIGINT NULL COMMENT '操作人ID',
  operator_name VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '操作人显示名',
  occurred_at DATETIME(3) NOT NULL COMMENT '业务发生时间',
  request_id VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '幂等键：同一 request_id 只落一条流水',
  reverse_of BIGINT NULL COMMENT 'REVERSE 红冲引用的原流水ID',
  remark VARCHAR(300) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL COMMENT '说明/盘点或作废原因',
  create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (ledger_id),
  UNIQUE KEY uk_ink_ledger_request(request_id),
  KEY idx_ink_ledger_color(color_no,direction),
  KEY idx_ink_ledger_batch(batch_id),
  KEY idx_ink_ledger_order(order_id),
  KEY idx_ink_ledger_reverse(reverse_of),
  CONSTRAINT fk_ink_ledger_batch FOREIGN KEY(batch_id) REFERENCES ink_batch(batch_id),
  CONSTRAINT fk_ink_ledger_order FOREIGN KEY(order_id) REFERENCES production_order(order_id),
  CONSTRAINT fk_ink_ledger_reverse FOREIGN KEY(reverse_of) REFERENCES ink_ledger(ledger_id),
  CONSTRAINT ck_ink_ledger_direction CHECK(direction IN (-1,1)),
  CONSTRAINT ck_ink_ledger_type CHECK(transaction_type IN ('IN','OUT','WRITE_OFF','ADJUST','REVERSE')),
  CONSTRAINT ck_ink_ledger_grams CHECK(grams>0)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT='油墨入出库流水（只增不改，结存由此重算）';
