-- 520_die_center_menu.sql
-- 任务码 dev-20261215-024（2026-12-15）：刀模菜单抽出为顶层「刀模中心」
--   ① 新增一级目录「刀模中心」M：parent_id=0、path=/die、component=layout/index.vue、
--      icon=SwitchFilled、order_num/sort=215、perms=NULL、route_name=DieCenter；
--   ② 现有 menu 375「刀模管理」改名「刀模台账」，从工程管理(90)改挂到「刀模中心」，
--      path 由 die 改为 ledger、route_name 由 EngineeringDieResource 改为 DieLedger；
--      component=views/engineering/resource/index.vue 与 perms=engineering:die-resource:view 保持不变，
--      menu_id 不变，sys_role_menu 中原有 375 授权行保留；
--   ③ menu 389「刀模导入」、449「刀模图纸」仍挂 375 下，本次不改；
--   ④ 新增二级菜单「刀模库位」C：parent=刀模中心、path=location、
--      component=views/inventory/warehouse/location.vue、perms=inventory:storage-location:view、
--      route_name=DieLocation、icon=Location；页面由前端按 route.name==='DieLocation' 锁死刀模仓 WH-DIE；
--   ⑤ 在「刀模库位」下建 6 个 F 按钮，沿用/补齐库存库位权限域
--      inventory:storage-location:{add,edit,delete,view,export,import}（不新造其它权限域；
--      后端导出仍按 view、导入仍按 add 校验）；
--   ⑥ 授权：给当前拥有 375 或 389/449 的角色（本迁移执行前为 1,12,14,15,16,17,18）
--      补授「刀模中心」+「刀模库位」+ 其 6 个按钮；不新增/删除 375、389、449 的原有授权行；
--      网版管理（旧）374 不动；不改工程管理下其他菜单。
-- 编号说明（2026-12-15 只读复核）：目标库 sys_config 的 ops.schema.applied / ops.schema.version
--   最大号 = 519；migrations 目录现存最大号 = 519（applied/519_die_location_slot.sql），故取 520。
--   执行前仍须用 `bash scripts/db-migrate.sh --status` 复核账本。
-- 幂等：顶层按 route_name/path 查重；库位按 route_name 查重；按钮按 parent+perms 查重；
--   授权按 (role_id, menu_id) 查重；可重复执行，结果不变。
-- 影响范围：仅 sys_menu（新增 8 行：1 顶层 + 1 库位 + 6 按钮；更新 2 行：375 与库位行）与
--   sys_role_menu（按角色补授新菜单/按钮）。不触碰业务表、不删旧菜单、不改 374。
-- 执行纪律：本卡只写 SQL 文件，不执行；执行需 Owner 手工全库备份（排除 hr_employee）并明确授权：
--   bash scripts/db-migrate.sh 520_die_center_menu.sql --yes --task dev-20261215-024 --backup <手工全库备份.sql>
-- risk: high（写 sys_menu / sys_role_menu，属权限迁移；执行前必须全库备份）
--
-- 执行后验收（只读）：
--   SELECT menu_id,menu_name,parent_id,order_num,path,component,menu_type,perms,icon,ancestors,route_name,visible,status
--     FROM sys_menu WHERE menu_id IN (375,389,449,374)
--        OR route_name IN ('DieCenter','DieLocation')
--        OR parent_id=(SELECT menu_id FROM sys_menu WHERE route_name='DieCenter')
--     ORDER BY menu_id;
--   期望：刀模中心 M parent=0 path=/die component=layout/index.vue icon=SwitchFilled route_name=DieCenter；
--         375 刀模台账 parent=刀模中心 path=ledger route_name=DieLedger，389/449 仍挂 375；
--         刀模库位 C parent=刀模中心 path=location route_name=DieLocation perms=inventory:storage-location:view；
--         库位下 6 个 F 按钮 perms 为 inventory:storage-location:{add,edit,delete,view,export,import}；
--         工程管理(90) 下不再出现 375；374 仍在 90 下且未改。
--   SELECT rm.role_id,GROUP_CONCAT(rm.menu_id ORDER BY rm.menu_id)
--     FROM sys_role_menu rm WHERE rm.menu_id IN (
--       SELECT menu_id FROM sys_menu WHERE route_name IN ('DieCenter','DieLocation')
--       UNION SELECT menu_id FROM sys_menu WHERE parent_id=(SELECT menu_id FROM sys_menu WHERE route_name='DieLocation')
--     ) GROUP BY rm.role_id;
--   期望：涉及角色 = 1,12,14,15,16,17,18（迁移前拥有 375/389/449 的角色），且每人涵盖顶层+库位+6 按钮。
--   另核 375 原授权：SELECT role_id,menu_id FROM sys_role_menu WHERE menu_id=375 ORDER BY role_id;
--   期望仍为 1,12,14,15,16,17,18，未增未删。
--
-- 回滚（手工，仅当权限迁移导致角色不可用）：
--   START TRANSACTION;
--   DELETE FROM sys_role_menu WHERE menu_id IN (
--     SELECT menu_id FROM sys_menu WHERE route_name IN ('DieCenter','DieLocation')
--     UNION SELECT menu_id FROM sys_menu WHERE parent_id=(SELECT menu_id FROM sys_menu WHERE route_name='DieLocation')
--   );
--   DELETE FROM sys_menu WHERE parent_id=(SELECT menu_id FROM sys_menu WHERE route_name='DieLocation') AND menu_type='F';
--   DELETE FROM sys_menu WHERE route_name='DieLocation';
--   UPDATE sys_menu SET parent_id=90, order_num=8, path='die', route_name='EngineeringDieResource',
--       ancestors='0,90', update_by='rollback', update_time=NOW() WHERE menu_id=375;
--   DELETE FROM sys_menu WHERE route_name='DieCenter';
--   COMMIT;

SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

START TRANSACTION;

-- 1) 顶层目录「刀模中心」
INSERT INTO sys_menu(menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,ancestors,route_name,requires_auth,sort,create_by,create_time,update_by,update_time,remark)
SELECT '刀模中心',0,215,'/die','layout/index.vue','1','0','M','0','0',NULL,'SwitchFilled','0','DieCenter','1',215,'die-menu',NOW(),'die-menu',NOW(),'dev-20261215-024：刀模中心一级菜单'
FROM DUAL
WHERE NOT EXISTS (
  SELECT 1 FROM sys_menu WHERE route_name='DieCenter' OR (parent_id=0 AND path='/die')
);
SET @die_center := (SELECT menu_id FROM sys_menu WHERE route_name='DieCenter' ORDER BY menu_id LIMIT 1);

-- 2) 375「刀模管理」→「刀模台账」：改挂新顶层、path=ledger、route=DieLedger
UPDATE sys_menu
SET menu_name='刀模台账',
    parent_id=@die_center,
    order_num=1,
    path='ledger',
    route_name='DieLedger',
    ancestors=CONCAT('0,',@die_center),
    update_by='die-menu',
    update_time=NOW()
WHERE menu_id=375
  AND @die_center IS NOT NULL;

-- 3) 二级菜单「刀模库位」（复用仓库位置页）
INSERT INTO sys_menu(menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,ancestors,route_name,requires_auth,sort,create_by,create_time,update_by,update_time,remark)
SELECT '刀模库位',@die_center,2,'location','views/inventory/warehouse/location.vue','1','0','C','0','0','inventory:storage-location:view','Location',CONCAT('0,',@die_center),'DieLocation','1',2,'die-menu',NOW(),'die-menu',NOW(),'dev-20261215-024：刀模库位（复用仓库位置页，锁 WH-DIE）'
FROM DUAL
WHERE @die_center IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM sys_menu WHERE route_name='DieLocation');
SET @die_location := (SELECT menu_id FROM sys_menu WHERE route_name='DieLocation' ORDER BY menu_id LIMIT 1);

-- 库位行重跑收敛（首次插入后为无变化更新）
UPDATE sys_menu
SET menu_name='刀模库位',
    parent_id=@die_center,
    order_num=2,
    path='location',
    component='views/inventory/warehouse/location.vue',
    menu_type='C',
    visible='0',
    status='0',
    perms='inventory:storage-location:view',
    icon='Location',
    ancestors=CONCAT('0,',@die_center),
    route_name='DieLocation',
    requires_auth='1',
    update_by='die-menu',
    update_time=NOW()
WHERE menu_id=@die_location
  AND @die_center IS NOT NULL;

-- 4) 刀模库位按钮：沿用库存库位权限域（add/edit/delete/view/export/import）
INSERT INTO sys_menu(menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,ancestors,route_name,requires_auth,sort,create_by,create_time,update_by,update_time,remark)
SELECT b.menu_name,@die_location,b.order_num,NULL,NULL,'1','0','F','1','0',b.perms,NULL,
       CONCAT('0,',@die_center,',',@die_location),NULL,'1',0,'die-menu',NOW(),'die-menu',NOW(),b.remark
FROM (
  SELECT '新增位置' AS menu_name, 1 AS order_num, 'inventory:storage-location:add' AS perms, 'dev-20261215-024：刀模库位新增位置' AS remark
  UNION ALL SELECT '编辑位置', 2, 'inventory:storage-location:edit', 'dev-20261215-024：刀模库位编辑位置'
  UNION ALL SELECT '删除位置', 3, 'inventory:storage-location:delete', 'dev-20261215-024：刀模库位删除位置'
  UNION ALL SELECT '位置查看', 4, 'inventory:storage-location:view', 'dev-20261215-024：刀模库位查看位置'
  UNION ALL SELECT '导出位置', 5, 'inventory:storage-location:export', 'dev-20261215-024：刀模库位导出位置'
  UNION ALL SELECT '导入位置', 6, 'inventory:storage-location:import', 'dev-20261215-024：刀模库位导入位置'
) b
WHERE @die_center IS NOT NULL
  AND @die_location IS NOT NULL
  AND NOT EXISTS (
    SELECT 1 FROM sys_menu m
     WHERE m.parent_id=@die_location AND m.menu_type='F' AND m.perms=b.perms
  );

-- 5) 授权：当前拥有 375 或 389/449 的角色 → 刀模中心 + 刀模库位 + 库位 6 个按钮
INSERT INTO sys_role_menu(role_id,menu_id)
SELECT r.role_id, m.menu_id
FROM (SELECT DISTINCT role_id FROM sys_role_menu WHERE menu_id IN (375,389,449)) r
JOIN sys_menu m
  ON m.menu_id IN (@die_center,@die_location)
  OR (m.parent_id=@die_location AND m.menu_type='F'
      AND m.perms IN ('inventory:storage-location:add','inventory:storage-location:edit',
                      'inventory:storage-location:delete','inventory:storage-location:view',
                      'inventory:storage-location:export','inventory:storage-location:import'))
WHERE @die_center IS NOT NULL
  AND @die_location IS NOT NULL
  AND NOT EXISTS (
    SELECT 1 FROM sys_role_menu rm WHERE rm.role_id=r.role_id AND rm.menu_id=m.menu_id
  );

COMMIT;
