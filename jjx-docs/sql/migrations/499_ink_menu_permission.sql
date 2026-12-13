-- 499_ink_menu_permission.sql
-- 任务码 dev-20261213-004（2026-12-13）：油墨管理菜单与权限迁移
--   ① 新增一级目录菜单「油墨管理」（parent_id=0，path=/ink，component=layout/index.vue，perms=NULL，icon=Brush）；
--   ② 现有「油墨调配」页（menu 450，component=views/engineering/ink-batch/index.vue）从工程管理(90)改挂到新目录，
--      menu_id、path(ink-batch)、component 均不变，仅 parent_id/ancestors 与 perms 调整：
--      perms 由 engineering:film:view 改为 ink:view，sys_role_menu 中 450 的授权行按 menu_id 原样保留；
--   ③ 新增按钮菜单「编辑油墨调配」(F) 挂 450 下，perms=ink:edit（ink:issue 留给后续领用卡，本次不建）；
--   ④ 角色补授：ENGINEERING 16-18、INVENTORY 22-24、PRODUCTION 28-32，另加超级管理员 1。
--      view（新目录 + menu 450）授给以上全部角色；edit（按钮 ink:edit）只授 1/16-18/28-32，
--      INVENTORY 22-24 本卡只读（油墨库存/需求页由 007/008 各自带权限后再授写权）。
--   旧权限码不做长期双轨：450 上不再保留 engineering:film:view 别名；菲林/网版等其它菜单仍在用该码，不受影响。
-- risk: high（写 sys_menu / sys_role_menu；按 CONVENTIONS §2 属迁移类变更，执行前必须由 Owner 手工全库备份，排除 hr_employee）
-- 执行纪律：本卡只写文件、不执行。执行需 Owner 明确授权：
--   bash scripts/db-migrate.sh 499_ink_menu_permission.sql --yes --task dev-20261213-004 --backup <手工全库备份.sql>
--
-- 执行前实测（2026-12-13，目标库 jjx_erp_db 只读核对）：
--   ops.schema.applied 最大号 = 498（498_engineering_work_item.sql 在本次定号时刚记账归档），目录现存最大号 = 498，故本文件取 499；
--   menu 450 油墨调配 parent_id=90 path=ink-batch component=views/engineering/ink-batch/index.vue
--     perms=engineering:film:view ancestors=0,90 menu_type=C icon=Brush order_num=45
--   menu 450 授权角色：1,16,17,18；menu 90（工程管理）授权角色：1,12,14,15,16,17,18
--   sys_menu MAX(menu_id)=476、AUTO_INCREMENT=477；不存在 parent_id=0 AND path='/ink' 的菜单，也不存在 ink:* 权限码；
--   engineering:film:view 目前仅由 menu 450/457/462/465 授予角色 1,16,17,18（450 改码后 16-18 仍从 457/462/465 保有 film:view）
--   本迁移按 path/perms 定位新菜单，不硬编码自增 ID（当前库执行后应为 477=油墨管理、478=编辑油墨调配），
--   避免与其它任务的自增插入撞号。
--
-- 影响范围：仅 sys_menu（新增 2 行、更新 1 行）与 sys_role_menu（补授约 30 行）；不触碰任何业务表，不改业务数据。
--   受影响角色需重新登录以刷新权限快照，否则前端菜单/按钮仍按旧快照显示。
--
-- 执行后验收（只读）：
--   SELECT menu_id,menu_name,parent_id,path,component,perms,icon,menu_type,visible,status,ancestors
--     FROM sys_menu WHERE (parent_id=0 AND path='/ink') OR menu_id=450 OR perms='ink:edit';
--   期望：油墨管理 M 目录 parent=0 path=/ink icon=Brush ancestors=0；
--         油墨调配 C 页 parent=<新目录> ancestors=0,<新目录> perms=ink:view path=ink-batch component 不变；
--         编辑油墨调配 F 按钮 parent=450 ancestors=0,<新目录>,450 perms=ink:edit，visible=1；
--   SELECT menu_id,GROUP_CONCAT(role_id ORDER BY role_id) FROM sys_role_menu
--     WHERE menu_id IN (<新目录>,450,<新按钮>) GROUP BY menu_id;
--   期望：前两者含 1,16,17,18,22,23,24,28,29,30,31,32；按钮含 1,16,17,18,28,29,30,31,32；
--   工程管理(90) 下不再出现「油墨调配」；全仓源码不再把 engineering:film:view / engineering:film:edit 用作油墨权限。
--
-- 回滚（手工，仅当权限迁移导致角色不可用；保留用户业务数据）：
--   START TRANSACTION;
--   DELETE FROM sys_role_menu WHERE menu_id IN (SELECT menu_id FROM sys_menu WHERE perms='ink:edit');
--   DELETE FROM sys_role_menu WHERE menu_id IN (SELECT menu_id FROM sys_menu WHERE parent_id=0 AND path='/ink');
--   DELETE FROM sys_role_menu WHERE menu_id=450 AND role_id IN (22,23,24,28,29,30,31,32);
--   DELETE FROM sys_menu WHERE perms='ink:edit';
--   DELETE FROM sys_menu WHERE parent_id=0 AND path='/ink';
--   UPDATE sys_menu SET parent_id=90, ancestors='0,90', perms='engineering:film:view',
--       update_by='rollback', update_time=NOW() WHERE menu_id=450;
--   COMMIT;

START TRANSACTION;

-- 1) 一级目录「油墨管理」：显式给 icon（避免旧默认值 '#' 造成侧边栏渲染报错，CONVENTIONS §3）
INSERT INTO sys_menu(menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,ancestors,route_name,requires_auth,sort,create_by,create_time,update_by,update_time,remark)
SELECT '油墨管理',0,215,'/ink','layout/index.vue','1','0','M','0','0',NULL,'Brush','0','InkManagement','1',215,'lead',NOW(),'lead',NOW(),'dev-20261213-004：油墨管理一级菜单'
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE parent_id=0 AND path='/ink');
SET @ink_root := (SELECT menu_id FROM sys_menu WHERE parent_id=0 AND path='/ink' ORDER BY menu_id LIMIT 1);

-- 2) menu 450「油墨调配」改挂新目录并换权限码；path/component/menu_id 不变，sys_role_menu 授权行按 menu_id 保留
UPDATE sys_menu c JOIN sys_menu p ON p.menu_id=@ink_root
SET c.parent_id = p.menu_id,
    c.ancestors = CONCAT('0,',p.menu_id),
    c.perms = 'ink:view',
    c.update_by = 'lead',
    c.update_time = NOW()
WHERE c.menu_id = 450;

-- 3) 按钮「编辑油墨调配」：ink:edit，挂 450 下
INSERT INTO sys_menu(menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,ancestors,requires_auth,sort,create_by,create_time,update_by,update_time,remark)
SELECT '编辑油墨调配',450,1,NULL,NULL,'1','0','F','1','0','ink:edit',NULL,CONCAT('0,',@ink_root,',450'),'1',0,'lead',NOW(),'lead',NOW(),'dev-20261213-004：油墨调配新增/修改'
WHERE @ink_root IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms='ink:edit');
SET @ink_edit := (SELECT menu_id FROM sys_menu WHERE perms='ink:edit' ORDER BY menu_id LIMIT 1);

-- 4) 角色补授：目录+450（ink:view）授 1/16-18/22-24/28-32
INSERT INTO sys_role_menu(role_id,menu_id)
SELECT r.role_id,m.menu_id
FROM (SELECT 1 AS role_id UNION ALL SELECT 16 UNION ALL SELECT 17 UNION ALL SELECT 18
      UNION ALL SELECT 22 UNION ALL SELECT 23 UNION ALL SELECT 24
      UNION ALL SELECT 28 UNION ALL SELECT 29 UNION ALL SELECT 30 UNION ALL SELECT 31 UNION ALL SELECT 32) r
JOIN sys_menu m ON m.menu_id IN (@ink_root,450)
WHERE @ink_root IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM sys_role_menu rm WHERE rm.role_id=r.role_id AND rm.menu_id=m.menu_id);

-- 5) 按钮 ink:edit 只授 1/16-18/28-32（INVENTORY 本卡只读）
INSERT INTO sys_role_menu(role_id,menu_id)
SELECT r.role_id,m.menu_id
FROM (SELECT 1 AS role_id UNION ALL SELECT 16 UNION ALL SELECT 17 UNION ALL SELECT 18
      UNION ALL SELECT 28 UNION ALL SELECT 29 UNION ALL SELECT 30 UNION ALL SELECT 31 UNION ALL SELECT 32) r
JOIN sys_menu m ON m.menu_id=@ink_edit
WHERE @ink_edit IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM sys_role_menu rm WHERE rm.role_id=r.role_id AND rm.menu_id=m.menu_id);

COMMIT;
