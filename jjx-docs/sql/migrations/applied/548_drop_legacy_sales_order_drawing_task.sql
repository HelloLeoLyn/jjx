-- 548_drop_legacy_sales_order_drawing_task.sql
-- 任务码：dev-20261222-019
-- 目标：删除迁移 498 本应删除、当前库残留的旧表 sales_order_drawing_task（旧出图任务，0 行，无代码引用）。
-- 影响：仅 DROP 旧表；不动 engineering_work_item 等新模型表。
-- 幂等：是（DROP TABLE IF EXISTS）；回滚：由旧备份恢复该表（业务已下线，不建议回滚）。
SET NAMES utf8mb4;

DROP TABLE IF EXISTS sales_order_drawing_task;
