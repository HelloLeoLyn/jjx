-- dev-20261208-159：工艺路线补生效/失效日期，与 BOM 对齐（支持按日期生效与列表展示）
-- 现有路线全部为 NULL（未设置生效日期），不影响既有数据与判断；页面显示为「—」到设置为止。
-- 备份口径：属表结构变更，执行前由 owner 手工做一次全库备份（jjx-docs/sql/backups/，只留最新一份）。

ALTER TABLE engineering_routing
  ADD COLUMN effective_date DATE NULL COMMENT '生效日期' AFTER approve_status,
  ADD COLUMN expiry_date DATE NULL COMMENT '失效日期' AFTER effective_date;
