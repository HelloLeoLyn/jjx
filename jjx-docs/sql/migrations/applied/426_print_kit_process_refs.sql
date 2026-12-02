-- 任务码 dev-20261202-022：同色缺墨跨工序去重后保留完整归属；旧行不猜测回填。
-- 读模型归属来自规范冻结需求；旧单工序字段保留兼容，复查后写入完整列表。
ALTER TABLE print_kit_shortage ADD COLUMN process_refs_json JSON NULL COMMENT '完整工序归属快照[{routingItemId,processName}]' AFTER process_name;
