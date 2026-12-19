-- dev-20261219-023：油墨管理菜单统一命名与层级调整（依赖 dev-20261219-022）
-- 编号说明：status 复核时 ops.schema.applied 最大 542、migrations 目录最大 544，本迁移取 545；
--           执行前请再次按 scripts/db-migrate.sh --status 复核，若 545 已被并发占用则顺延，不要抢号。
-- 目标（只改 sys_menu 的可见菜单名称/层级/排序/祖先字段，不改页面业务、不改权限、不改角色授权）：
--   1) 原 477 → 495 油墨原料分组不再可见；495 保留为隐藏出库路由分组，路径 raw 不变，仅供 501/502 隐藏路由继续承载。
--   2) 496-500 提升为 477 直属可见菜单，path 补 raw/ 前缀，完整 URL 仍为原 /ink/raw/...；component/route_name/perms 不变。
--   3) 可见名称去掉“原料”：油墨档案/油墨库存/油墨收发明细/油墨出库/油墨盘点；
--      480 由“油墨库存”改为“调配油墨库存”，与 497“油墨库存”区分，避免重名。
--   4) 排序保持原分组内顺序：496-500 为 10-14，其后 508(15)/479(20)/480(30)/494(35)/481(40)/450(45) 不变。
--   5) 隐藏路由 501/502 及按钮 503/504/505 也统一去掉“原料”命名；路径、route_name、perms、父子关系均保持可访问。
-- 不变项：sys_role_menu 不改，所有角色对 477/495/496/497/498/499/500/501/502/503/504/505 的授权保留；
--         sys_menu.component/route_name/perms/status 不改；不新增/删除菜单；不改其它菜单。
-- 幂等：所有更新按 menu_id 幂等覆盖；重复执行结果一致。
-- 回滚（手工）：恢复以下原值：
--   495: name=油墨原料, visible=0, order_num=10, sort=10
--   496: parent=495,path=material,name=原料档案,order_num=1,sort=1,ancestors=0,477,495
--   497: parent=495,path=stock,name=原料库存,order_num=2,sort=2,ancestors=0,477,495
--   498: parent=495,path=transaction,name=收发明细,order_num=3,sort=3,ancestors=0,477,495
--   499: parent=495,path=outbound,name=原料出库,order_num=4,sort=4,ancestors=0,477,495
--   500: parent=495,path=stocktake,name=原料盘点,order_num=5,sort=5,ancestors=0,477,495
--   480: name=油墨库存
--   501/502/503/504/505: 原名称见变更前菜单树；路径/父级不变
-- risk: high（写 sys_menu；执行前须使用手工全库备份，排除 hr_employee）

SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

UPDATE sys_menu SET menu_name='油墨档案', parent_id=477, path='raw/material', ancestors='0,477',
    order_num=10, sort=10, update_by='dev-20261219-023', update_time=NOW()
WHERE menu_id=496;

UPDATE sys_menu SET menu_name='油墨库存', parent_id=477, path='raw/stock', ancestors='0,477',
    order_num=11, sort=11, update_by='dev-20261219-023', update_time=NOW()
WHERE menu_id=497;

UPDATE sys_menu SET menu_name='油墨收发明细', parent_id=477, path='raw/transaction', ancestors='0,477',
    order_num=12, sort=12, update_by='dev-20261219-023', update_time=NOW()
WHERE menu_id=498;

UPDATE sys_menu SET menu_name='油墨出库', parent_id=477, path='raw/outbound', ancestors='0,477',
    order_num=13, sort=13, update_by='dev-20261219-023', update_time=NOW()
WHERE menu_id=499;

UPDATE sys_menu SET menu_name='油墨盘点', parent_id=477, path='raw/stocktake', ancestors='0,477',
    order_num=14, sort=14, update_by='dev-20261219-023', update_time=NOW()
WHERE menu_id=500;

UPDATE sys_menu SET menu_name='调配油墨库存', update_by='dev-20261219-023', update_time=NOW()
WHERE menu_id=480;

UPDATE sys_menu SET menu_name='油墨出库路由', visible='1', order_num=99, sort=99,
    update_by='dev-20261219-023', update_time=NOW()
WHERE menu_id=495;

UPDATE sys_menu SET menu_name='油墨出库新建', update_by='dev-20261219-023', update_time=NOW()
WHERE menu_id=501;
UPDATE sys_menu SET menu_name='油墨出库编辑', update_by='dev-20261219-023', update_time=NOW()
WHERE menu_id=502;

UPDATE sys_menu SET menu_name='编辑油墨档案', ancestors='0,477,496',
    update_by='dev-20261219-023', update_time=NOW()
WHERE menu_id=503;
UPDATE sys_menu SET menu_name='油墨出库操作', ancestors='0,477,499',
    update_by='dev-20261219-023', update_time=NOW()
WHERE menu_id=504;
UPDATE sys_menu SET menu_name='油墨盘点操作', ancestors='0,477,500',
    update_by='dev-20261219-023', update_time=NOW()
WHERE menu_id=505;
