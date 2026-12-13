-- 504_order_work_item_dispatch_error.sql
-- dev-20261213-003 返工（2026-12-13）：审核通过后工程任务派发失败的可重试错误标记。
-- 任务书原写迁移 503，但 503_ink_ledger.sql 已被其他在制任务占用（未提交/未执行），顺延为 504。
-- risk: low（只加一列；不改任务表、唯一键、派发规则）
--
-- 回滚：ALTER TABLE sales_order DROP COLUMN work_item_dispatch_error;

SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

ALTER TABLE sales_order
  ADD COLUMN work_item_dispatch_error VARCHAR(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL
    COMMENT '审核通过后工程任务派发失败原因；重试成功后清空';
