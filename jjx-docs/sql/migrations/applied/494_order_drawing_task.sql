-- 494_order_drawing_task.sql
-- 任务码：dev-20261212-016（确认书流程第 3 卡：工程出图任务与工厂图片归属闭环）
-- 目的：
--   1) 新增订单明细级「工程出图任务」事实表：审核结论为新出图时派发，完成时上传工厂确认图并回写齐套；
--      同一明细未完成（PENDING）只允许一条，用生成列唯一键兜底并发重复发起。
--   2) 登记出图任务页面与按钮权限，并给出图链路的工程/销售角色授权（权限域独立于订单编辑）。
-- 建表准入（CONVENTIONS §15.2）：
--   - 独立生命周期（待出图/已出图/已撤回/已失效），被确认书工作台（017）与订单明细引用；
--   - 明细 1:N 任务历史 + 未完成唯一约束，需要库级唯一键与状态 CHECK；
--   - 需要独立页面、按钮权限与操作留痕，无法用订单主状态、sys_task 待办或确认事实表承载
--     （确认事实只存结论/图片，不存任务生命周期与催办/撤回原因）。
--   提案与实施记录：jjx-docs/history/order-drawing-task-dev-20261212-016.md。
-- 口径：
--   - 不存第二份齐套状态：齐套仍由 sales_order_confirmation 的当前事实推导；
--   - 作业规范标准确认图只是模板，本表只记「要出图」，图片必须来自 order_confirmation_item 附件来源；
--   - 菜单按 perms 判重；授权按 role_key + menu_id 判重，可重复执行。
-- 回滚（须确认没有出图业务后另出迁移，不自动删除业务记录）：
--   DELETE FROM sys_role_menu WHERE menu_id IN (SELECT menu_id FROM sys_menu WHERE perms LIKE 'sales:order:confirmation:drawing%');
--   DELETE FROM sys_menu WHERE perms LIKE 'sales:order:confirmation:drawing%';
--   DROP TABLE IF EXISTS sales_order_drawing_task;
-- risk: low（仅新增表 + 菜单/权限，不改历史订单与确认事实）。
SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS sales_order_drawing_task (
  task_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  order_id BIGINT NOT NULL,
  order_item_id BIGINT NOT NULL,
  customer_id BIGINT NOT NULL,
  product_id BIGINT NOT NULL,
  spec_version_id BIGINT NOT NULL COMMENT '派发时的作业规范版本（已发布）',
  confirmation_record_id BIGINT NOT NULL COMMENT '派发所依据的 sales_order_confirmation.id，完成时须仍是当前版本',
  basis_hash CHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '派发时的工程指纹（schema=1）',
  customer_version VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  change_description VARCHAR(1000) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  history_record_id BIGINT NULL COMMENT '销售申报沿用的历史确认事实；仅作参考，不等于本单图片',
  expect_date DATE NULL COMMENT '期望出图日期：明细约定交期，未填回退订单交期',
  status VARCHAR(16) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'PENDING/DONE/WITHDRAWN/INVALID',
  attachment_id BIGINT NULL COMMENT '完成时冻结的工厂确认图附件（sys_attachment.id）',
  urge_count INT NOT NULL DEFAULT 0,
  last_urge_time DATETIME NULL,
  close_reason VARCHAR(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL COMMENT '撤回/失效原因',
  reopen_from_task_id BIGINT NULL COMMENT '重开来源任务（旧任务保留，不覆盖）',
  complete_by VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL,
  complete_time DATETIME NULL,
  create_by VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
  create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  update_by VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL,
  update_time DATETIME(3) NULL,
  active_item_id BIGINT GENERATED ALWAYS AS (IF(status = 'PENDING', order_item_id, NULL)) STORED
    COMMENT '未完成任务唯一键：同一明细仅一条 PENDING，其余状态为 NULL',
  UNIQUE KEY uk_drawing_task_active (active_item_id),
  KEY idx_drawing_task_item (order_item_id, task_id),
  KEY idx_drawing_task_status (status, expect_date),
  KEY idx_drawing_task_order (order_id, task_id),
  CONSTRAINT chk_drawing_task_status CHECK (status IN ('PENDING','DONE','WITHDRAWN','INVALID'))
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci
  COMMENT='订单明细工程出图任务（审核通过派发，完成回写确认齐套；只增不改，状态流转不覆盖）';

-- 页面：工程管理 → 出图任务
INSERT INTO sys_menu
  (menu_name, parent_id, order_num, path, component, is_frame, is_cache, menu_type,
   visible, status, perms, icon, ancestors, requires_auth, sort, create_by, create_time,
   update_by, update_time, remark)
SELECT '出图任务', 90, 10, 'drawing-task', 'views/engineering/drawing-task/index.vue', '1', '0', 'C',
       '1', '0', 'sales:order:confirmation:drawing:view', 'Picture', '0,90', '1', 0,
       'lead', NOW(), 'lead', NOW(),
       'dev-20261212-016：订单审核结论为新出图后派给工程的出图任务'
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'sales:order:confirmation:drawing:view');

-- 按钮：完成出图（含上传、重开）/ 催办 / 撤回
INSERT INTO sys_menu
  (menu_name, parent_id, order_num, path, component, is_frame, is_cache, menu_type,
   visible, status, perms, icon, ancestors, requires_auth, sort, create_by, create_time,
   update_by, update_time, remark)
SELECT '完成工程出图', m.menu_id, 1, NULL, NULL, '1', '0', 'F',
       '1', '0', 'sales:order:confirmation:drawing:edit', NULL, '0,90', '1', 0,
       'lead', NOW(), 'lead', NOW(), 'dev-20261212-016：上传工厂确认图、完成与重开'
FROM sys_menu m
WHERE m.perms = 'sales:order:confirmation:drawing:view'
  AND NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'sales:order:confirmation:drawing:edit');

INSERT INTO sys_menu
  (menu_name, parent_id, order_num, path, component, is_frame, is_cache, menu_type,
   visible, status, perms, icon, ancestors, requires_auth, sort, create_by, create_time,
   update_by, update_time, remark)
SELECT '催办出图任务', m.menu_id, 2, NULL, NULL, '1', '0', 'F',
       '1', '0', 'sales:order:confirmation:drawing:manage', NULL, '0,90', '1', 0,
       'lead', NOW(), 'lead', NOW(), 'dev-20261212-016：催办与撤回出图任务'
FROM sys_menu m
WHERE m.perms = 'sales:order:confirmation:drawing:view'
  AND NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'sales:order:confirmation:drawing:manage');

-- 授权：查看给工程/销售；完成给工程；催办撤回给销售（权限域独立，不沿用订单编辑权限）
INSERT INTO sys_role_menu (role_id, menu_id)
SELECT r.role_id, m.menu_id
FROM sys_role r
JOIN sys_menu m ON m.perms IN ('sales:order:confirmation:drawing:view',
                               'sales:order:confirmation:drawing:edit',
                               'sales:order:confirmation:drawing:manage')
WHERE (r.role_key IN ('engineering:all', 'engineering:ops')
       OR (r.role_key IN ('sales:all', 'sales:ops', 'sales:review')
           AND m.perms IN ('sales:order:confirmation:drawing:view',
                           'sales:order:confirmation:drawing:manage')))
  AND NOT EXISTS (SELECT 1 FROM sys_role_menu rm WHERE rm.role_id = r.role_id AND rm.menu_id = m.menu_id);
