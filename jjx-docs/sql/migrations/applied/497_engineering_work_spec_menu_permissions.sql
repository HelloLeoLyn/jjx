-- 497_engineering_work_spec_menu_permissions.sql
-- dev-20261213-001（2026-12-13）：把「产品作业规范」收口为工程域主数据
--   ① 菜单 407 改名「工程作业规范」，从产品管理(6)移到工程管理(90)，路径 spec → work-spec；
--   ② 菜单号 407/405/406/418 不变，sys_role_menu 按 menu_id 保留，不补授不回收；
--   ③ 权限统一为 engineering:work-spec:*（view/edit/export/publish），不保留旧权限码别名。
-- risk: low（仅订正 sys_menu 的 4 行；不涉及业务表、不写 sys_role_menu）
--
-- 执行前实测（2026-12-13）：
--   407 产品作业规范 parent_id=6  path=spec  perms=product:spec:view    ancestors=0,6
--   405 编辑作业规范   parent_id=407 perms=engineering:spec:edit         ancestors=0,6,407
--   406 导出打印作业规范 parent_id=407 perms=engineering:spec:export     ancestors=0,6,407
--   418 发布作业规范版本 parent_id=407 perms=product:work-spec:publish   ancestors=0,6,407
--   407 授权角色：admin,product:all,product:ops,product:review,engineering:all,engineering:ops
--   405 授权角色：admin,product:ops,engineering:all,engineering:ops
--   406 授权角色：admin,engineering:all,engineering:ops
--   418 授权角色：同 407
--
-- 执行后验收：
--   工程管理(90)下出现「工程作业规范」，产品管理(6)下不再出现；
--   405/406/418 仍挂在 407 下，ancestors 为 0,90,407；
--   sys_role_menu 中 menu_id IN (405,406,407,418) 的行数与授权角色不变；
--   全仓源码 grep product:spec: / engineering:spec: / product:work-spec:publish 为 0。
--
-- 回滚（手工，仅当权限迁移导致角色不可用时；保留用户当前数据）：
--   START TRANSACTION;
--   UPDATE sys_menu SET menu_name='产品作业规范', parent_id=6, path='spec',
--       perms='product:spec:view', ancestors='0,6', update_by='rollback', update_time=NOW()
--    WHERE menu_id=407;
--   UPDATE sys_menu SET perms='engineering:spec:edit', ancestors='0,6,407',
--       update_by='rollback', update_time=NOW() WHERE menu_id=405;
--   UPDATE sys_menu SET perms='engineering:spec:export', ancestors='0,6,407',
--       update_by='rollback', update_time=NOW() WHERE menu_id=406;
--   UPDATE sys_menu SET perms='product:work-spec:publish', ancestors='0,6,407',
--       update_by='rollback', update_time=NOW() WHERE menu_id=418;
--   COMMIT;

START TRANSACTION;

-- 1) 菜单 407：改名、移到工程管理、路径改为 work-spec、权限统一
UPDATE sys_menu
SET menu_name = '工程作业规范',
    parent_id = 90,
    path = 'work-spec',
    perms = 'engineering:work-spec:view',
    ancestors = '0,90',
    update_by = 'lead',
    update_time = NOW()
WHERE menu_id = 407;

-- 2) 子按钮 405/406/418：菜单号与父级不变，只换权限码并同步祖先链
UPDATE sys_menu
SET perms = 'engineering:work-spec:edit',
    ancestors = '0,90,407',
    update_by = 'lead',
    update_time = NOW()
WHERE menu_id = 405;

UPDATE sys_menu
SET perms = 'engineering:work-spec:export',
    ancestors = '0,90,407',
    update_by = 'lead',
    update_time = NOW()
WHERE menu_id = 406;

UPDATE sys_menu
SET perms = 'engineering:work-spec:publish',
    ancestors = '0,90,407',
    update_by = 'lead',
    update_time = NOW()
WHERE menu_id = 418;

COMMIT;
