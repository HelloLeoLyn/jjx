-- dev-20261209-018：菜单管理优化——挂在目录上的操作按钮归位到所属页面。
-- 依据：用户 2026-12-09 选择「1）C + 2）A」：同类按钮归位；我出迁移脚本+任务卡，用户备份后执行。
-- risk: low（只改 sys_menu 的父级/祖先/排序；不涉及权限串、授权和业务数据）
-- 前置：用户手工全库备份（排除 hr_employee），用 scripts/db-migrate.sh 执行、记账、归档。
-- 范围（13 条按钮）：
--   206-210 新增/编辑/删除/审核/驳回BOM        → 9   BOM管理
--   213/214 新增/编辑工序                       → 67  标准工序
--   452     工程图片维护                        → 451 工程图片
--   97/98   设置首页/删除产品                   → 7   产品列表
--   292-294 报工查询/审批/代报工                → 48  工序执行
-- 不动：371-373 工艺资源（403 迁移有意挂 90，刀模管理 375 与网框与绷网 441 两页共用）、
--       221/222 编辑/删除工程（对应页面已停用）、332/323/331 工作台（首页页签开关，不是页面按钮）。
-- 影响：路由生成跳过 F、权限串按 sys_role_menu 取，功能与授权均不变，只改菜单树/角色授权树层级。
-- 回退：从备份恢复这 13 行的 parent_id/ancestors/order_num/update_by/update_time。
SET NAMES utf8mb4;
START TRANSACTION;

-- BOM：父级 90 → 9，排在 BOM管理 页下 1-5
UPDATE sys_menu SET parent_id=9, ancestors='0,90,9',
  order_num=CASE menu_id WHEN 206 THEN 1 WHEN 207 THEN 2 WHEN 208 THEN 3 WHEN 209 THEN 4 WHEN 210 THEN 5 END,
  update_by='lead', update_time=NOW()
WHERE menu_id IN (206,207,208,209,210) AND parent_id=90;

-- 标准工序：父级 90 → 67
UPDATE sys_menu SET parent_id=67, ancestors='0,90,67',
  order_num=CASE menu_id WHEN 213 THEN 1 WHEN 214 THEN 2 END,
  update_by='lead', update_time=NOW()
WHERE menu_id IN (213,214) AND parent_id=90;

-- 工程图片：父级 90 → 451；顺带补齐 451 缺失的 ancestors
UPDATE sys_menu SET ancestors='0,90', update_by='lead', update_time=NOW()
WHERE menu_id=451 AND ancestors IS NULL;
UPDATE sys_menu SET parent_id=451, ancestors='0,90,451', order_num=1,
  update_by='lead', update_time=NOW()
WHERE menu_id=452 AND parent_id=90;

-- 产品列表：父级 6 → 7，排在 106-109 之后（5、6）
UPDATE sys_menu SET parent_id=7, ancestors='0,6,7',
  order_num=CASE menu_id WHEN 97 THEN 5 WHEN 98 THEN 6 END,
  update_by='lead', update_time=NOW()
WHERE menu_id IN (97,98) AND parent_id=6;

-- 工序执行：父级 43 → 48，排在 144-149 之后（7、8、9）
UPDATE sys_menu SET parent_id=48, ancestors='0,43,48',
  order_num=CASE menu_id WHEN 292 THEN 7 WHEN 293 THEN 8 WHEN 294 THEN 9 END,
  update_by='lead', update_time=NOW()
WHERE menu_id IN (292,293,294) AND parent_id=43;

COMMIT;
