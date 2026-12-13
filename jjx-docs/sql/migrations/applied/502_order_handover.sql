-- 502_order_handover.sql
-- dev-20261213-003（2026-12-13）：订单交接确认
--   ① sales_order_product 增加 need_sample（0 不需要/1 需打样/2 已生成样品单/-1 生成失败待重试）；
--   ② sales_order 增加 handover_note（交接说明）与 sample_create_error（打样生成失败原因，可重试）；
--   ③ 登记双轨开关 sales.order.handover.new-gates，默认 true（新逻辑）；false 时保留旧 017/018 门禁只读分支。
-- 说明：任务书原写迁移 499，但 499/500 已被 ink 任务占用（账本 500），顺延为 502；501 为其他任务待办文件，未触碰。
-- risk: low（只加列/配置，不改历史数据）
--
-- 回滚（手工；新逻辑已产生业务数据时不得直接删列）：
--   DELETE FROM sys_config WHERE config_key='sales.order.handover.new-gates';
--   ALTER TABLE sales_order_product DROP COLUMN need_sample;
--   ALTER TABLE sales_order DROP COLUMN sample_create_error, DROP COLUMN handover_note;

SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

ALTER TABLE sales_order_product
  ADD COLUMN need_sample TINYINT NOT NULL DEFAULT 0
    COMMENT '交接页打样需求：0不需要/1需打样/2已生成样品单/-1生成失败待重试';

ALTER TABLE sales_order
  ADD COLUMN handover_note VARCHAR(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL
    COMMENT '订单交接确认说明（商务填写）';

ALTER TABLE sales_order
  ADD COLUMN sample_create_error VARCHAR(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL
    COMMENT '审核通过后自动生成样品单的失败原因；可重试，成功后清空';

INSERT INTO sys_config(config_key, config_value, config_name, config_group, remark, sort_order, is_active)
SELECT 'sales.order.handover.new-gates', 'true', '订单交接新门禁开关', 'sales',
       'true=商务提交/审核不依赖工程资料（默认）；false=保留旧 017/018 门禁只读分支至 2026-12-31',
       90, 1
WHERE NOT EXISTS (SELECT 1 FROM sys_config WHERE config_key='sales.order.handover.new-gates');
