-- 470_film_copy_status_issued.sql
-- 任务码：dev-20261209-013
-- 目的：恢复「出片申请 → 出片登记 → 回片登记 → 可用」三段式后，film_copy.status 增加
--       ISSUED（待回片）：REQUESTED=待出片、ISSUED=待回片、AVAILABLE=可用、DESTROYED=报废。
-- 影响：只更新 status 列注释，不改类型、默认值、约束与任何已有数据；历史可用底片与拼版片不动。
-- 幂等：是（重复执行写同一列定义与注释）。
-- 回滚：把 COMMENT 改回 'REQUESTED/AVAILABLE/REMAINING/EXHAUSTED/ARCHIVED/DESTROYED/CANCELLED'；
--       业务回滚前须先确认没有 ISSUED 状态的片。
SET NAMES utf8mb4;

ALTER TABLE film_copy
  MODIFY COLUMN status varchar(24) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci
  NOT NULL DEFAULT 'AVAILABLE'
  COMMENT 'REQUESTED/ISSUED/AVAILABLE/REMAINING/EXHAUSTED/ARCHIVED/DESTROYED/CANCELLED';
