-- dev-20261215-012: 菲林印刷方向及要求独立保存；print_side继续保留印刷方式，finish承接色版备注。
-- 仅新增可空列，不改已有色版及已发布版本快照。执行前需用户手工全库备份（排除hr_employee）。
ALTER TABLE style ADD COLUMN print_options JSON NULL COMMENT '印刷要求：direction正反方向，tags工艺标签' AFTER print_side;
