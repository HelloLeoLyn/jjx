-- dev-20261216-007：油墨管理（477）下新增「油墨原料」入口与权限（原料档案/原料库存/收发明细/原料出库/原料盘点）。
-- 编号说明：ops.schema.applied 最大号 524（524_ink_unit_gram 已由他人执行并记账）、migrations 目录最大号 524，
--           本迁移顺延取 525；执行前请再按 scripts/db-migrate.sh --status 复核，若账本/目录又增长则顺延，不要抢号。
-- 口径（Owner 已定）：
--   ① 油墨是独立模块、油墨管理员一人管到底；原料库存底层仍复用库存模块同一套表与逻辑（inventory_material /
--      inventory_stock / inventory_stock_item / inventory_transaction 等），不新建表、不复制账本、不写业务数据。
--   ② 仅操作 materialMeta=INK 的物料与 WH-RAW（原料仓）；原料入库仍走采购收货，本迁移不新增入库菜单。
--   ③ 权限区分：读 ink:view、原料档案写 ink:edit、原料出库/盘点写 ink:issue；不走 inventory:*。
--   ④ 角色口径：
--      - view（分组 + 原料档案/原料库存/收发明细/原料出库/原料盘点）：按现有拥有 ink:view 菜单的角色补授
--        （当前为 1,16,17,18,22,23,24,28,29,30,31,32）；
--      - ink:edit（原料档案新建/编辑按钮）：按现有拥有 ink:edit 菜单的角色补授（当前为 1,16,17,18,28,29,30,31,32）；
--      - ink:issue（原料出库/原料盘点写操作按钮 + 出库新建/编辑隐藏路由）：按与 ink:edit 相同角色口径补授
--        （当前为 1,16,17,18,28,29,30,31,32）。
--      - INVENTORY 角色 22/23/24：本迁移只保留其既有 ink:view（只读），不授 ink:edit / ink:issue 写权；如业务需要
--        INVENTORY 也写油墨原料，另开授权任务确认后再补，不在本迁移内擅自扩权。
--   ⑤ 新增菜单：油墨原料分组 M(path=raw) 及 5 个 C 页（复用库存页面，scope=INK 由前端包装页传入组件）：
--      原料档案 material（views/ink/raw/material.vue）/ 原料库存 stock（views/ink/raw/stock.vue）/
--      收发明细 transaction（views/ink/raw/transaction.vue）/ 原料出库 outbound（views/ink/raw/outbound.vue）/
--      原料盘点 stocktake（views/ink/raw/stocktake.vue）；另加隐藏路由 原料出库新建 outbound/create 与
--      原料出库编辑 outbound/edit/:id（同 outbound-create.vue，perms=ink:issue）。所有菜单显式写合法 icon，
--      不依赖列默认值。
--   ⑥ 权限按钮 F：原料档案下「编辑油墨原料」perms=ink:edit；原料出库下「原料出库操作」perms=ink:issue；
--      原料盘点下「原料盘点操作」perms=ink:issue。
-- 幂等：所有 INSERT 均按 parent_id+path 或 perms 先查后建；角色授权按 role_id+menu_id 先查后插；可重复执行。
-- 只写不执行：本文件落盘后由 Owner 手工备份（排除 hr_employee）并通过 scripts/db-migrate.sh 执行。
-- 回滚（手工）：按本迁移新增的 parent_id=477/path=raw 分组及其子菜单（含 ink:issue 按钮）先删 sys_role_menu，
--   再删 sys_menu；不动 450/477/478/479/480/481/494 等既有菜单与授权，不动任何业务表。
-- risk: high（写 sys_menu / sys_role_menu；执行前需 Owner 手工全库备份，排除 hr_employee）

SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

DELIMITER $$
DROP PROCEDURE IF EXISTS jjx_ink_raw_menu_525$$
CREATE PROCEDURE jjx_ink_raw_menu_525()
BEGIN
  DECLARE ink_parent BIGINT;
  DECLARE raw_group BIGINT;
  DECLARE m_material BIGINT;
  DECLARE m_stock BIGINT;
  DECLARE m_transaction BIGINT;
  DECLARE m_outbound BIGINT;
  DECLARE m_stocktake BIGINT;
  DECLARE m_out_create BIGINT;
  DECLARE m_out_edit BIGINT;
  DECLARE b_edit BIGINT;
  DECLARE b_issue_out BIGINT;
  DECLARE b_issue_st BIGINT;

  SELECT MIN(menu_id) INTO ink_parent FROM sys_menu WHERE parent_id=0 AND TRIM(BOTH '/' FROM path)='ink';
  IF ink_parent IS NULL THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='请先执行499油墨管理菜单迁移';
  END IF;

  -- 1) 分组「油墨原料」
  INSERT INTO sys_menu(menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,ancestors,route_name,requires_auth,sort,create_by,create_time,remark)
  SELECT '油墨原料',ink_parent,10,'raw',NULL,'1','0','M','0','0','ink:view','Box',CONCAT('0,',ink_parent),'InkRaw','1',10,'ink-raw',NOW(),'dev-20261216-007：油墨原料分组'
  WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE parent_id=ink_parent AND path='raw' AND menu_type='M');
  SELECT menu_id INTO raw_group FROM sys_menu WHERE parent_id=ink_parent AND path='raw' AND menu_type='M' ORDER BY menu_id LIMIT 1;

  -- 2) 五个可见子页（组件为 views/ink/raw 包装页，内部复用库存页并传 scope=INK）
  INSERT INTO sys_menu(menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,ancestors,route_name,requires_auth,sort,create_by,create_time,remark)
  SELECT '原料档案',raw_group,1,'material','views/ink/raw/material.vue','1','0','C','0','0','ink:view','List',CONCAT('0,',ink_parent,',',raw_group),'InkRawMaterial','1',1,'ink-raw',NOW(),'dev-20261216-007：油墨原料档案'
  WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE parent_id=raw_group AND path='material');
  INSERT INTO sys_menu(menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,ancestors,route_name,requires_auth,sort,create_by,create_time,remark)
  SELECT '原料库存',raw_group,2,'stock','views/ink/raw/stock.vue','1','0','C','0','0','ink:view','Box',CONCAT('0,',ink_parent,',',raw_group),'InkRawStock','1',2,'ink-raw',NOW(),'dev-20261216-007：油墨原料库存'
  WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE parent_id=raw_group AND path='stock');
  INSERT INTO sys_menu(menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,ancestors,route_name,requires_auth,sort,create_by,create_time,remark)
  SELECT '收发明细',raw_group,3,'transaction','views/ink/raw/transaction.vue','1','0','C','0','0','ink:view','Tickets',CONCAT('0,',ink_parent,',',raw_group),'InkRawTransaction','1',3,'ink-raw',NOW(),'dev-20261216-007：油墨原料收发明细'
  WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE parent_id=raw_group AND path='transaction');
  INSERT INTO sys_menu(menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,ancestors,route_name,requires_auth,sort,create_by,create_time,remark)
  SELECT '原料出库',raw_group,4,'outbound','views/ink/raw/outbound.vue','1','0','C','0','0','ink:view','RemoveFilled',CONCAT('0,',ink_parent,',',raw_group),'InkRawOutbound','1',4,'ink-raw',NOW(),'dev-20261216-007：油墨原料出库'
  WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE parent_id=raw_group AND path='outbound');
  INSERT INTO sys_menu(menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,ancestors,route_name,requires_auth,sort,create_by,create_time,remark)
  SELECT '原料盘点',raw_group,5,'stocktake','views/ink/raw/stocktake.vue','1','0','C','0','0','ink:view','Check',CONCAT('0,',ink_parent,',',raw_group),'InkRawStocktake','1',5,'ink-raw',NOW(),'dev-20261216-007：油墨原料盘点'
  WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE parent_id=raw_group AND path='stocktake');

  -- 3) 出库新建/编辑隐藏路由（写操作，perms=ink:issue）
  INSERT INTO sys_menu(menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,ancestors,route_name,requires_auth,sort,create_by,create_time,remark)
  SELECT '原料出库新建',raw_group,6,'outbound/create','views/ink/raw/outbound-create.vue','1','0','C','1','0','ink:issue','Plus',CONCAT('0,',ink_parent,',',raw_group),'InkRawOutboundCreate','1',6,'ink-raw',NOW(),'dev-20261216-007：油墨原料出库新建（隐藏路由）'
  WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE parent_id=raw_group AND path='outbound/create');
  INSERT INTO sys_menu(menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,ancestors,route_name,requires_auth,sort,create_by,create_time,remark)
  SELECT '原料出库编辑',raw_group,7,'outbound/edit/:id','views/ink/raw/outbound-create.vue','1','0','C','1','0','ink:issue','Edit',CONCAT('0,',ink_parent,',',raw_group),'InkRawOutboundEdit','1',7,'ink-raw',NOW(),'dev-20261216-007：油墨原料出库编辑（隐藏路由）'
  WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE parent_id=raw_group AND path='outbound/edit/:id');

  SELECT menu_id INTO m_material FROM sys_menu WHERE parent_id=raw_group AND path='material' ORDER BY menu_id LIMIT 1;
  SELECT menu_id INTO m_stock FROM sys_menu WHERE parent_id=raw_group AND path='stock' ORDER BY menu_id LIMIT 1;
  SELECT menu_id INTO m_transaction FROM sys_menu WHERE parent_id=raw_group AND path='transaction' ORDER BY menu_id LIMIT 1;
  SELECT menu_id INTO m_outbound FROM sys_menu WHERE parent_id=raw_group AND path='outbound' ORDER BY menu_id LIMIT 1;
  SELECT menu_id INTO m_stocktake FROM sys_menu WHERE parent_id=raw_group AND path='stocktake' ORDER BY menu_id LIMIT 1;
  SELECT menu_id INTO m_out_create FROM sys_menu WHERE parent_id=raw_group AND path='outbound/create' ORDER BY menu_id LIMIT 1;
  SELECT menu_id INTO m_out_edit FROM sys_menu WHERE parent_id=raw_group AND path='outbound/edit/:id' ORDER BY menu_id LIMIT 1;

  -- 4) 按钮权限点：ink:edit（原料档案写）与 ink:issue（原料出库/盘点写）
  INSERT INTO sys_menu(menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,ancestors,requires_auth,sort,create_by,create_time,remark)
  SELECT '编辑油墨原料',m_material,1,NULL,NULL,'1','0','F','1','0','ink:edit',NULL,CONCAT('0,',ink_parent,',',raw_group,',',m_material),'1',0,'ink-raw',NOW(),'dev-20261216-007：油墨原料档案新增/修改'
  WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE parent_id=m_material AND perms='ink:edit');
  SELECT menu_id INTO b_edit FROM sys_menu WHERE parent_id=m_material AND perms='ink:edit' ORDER BY menu_id LIMIT 1;

  INSERT INTO sys_menu(menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,ancestors,requires_auth,sort,create_by,create_time,remark)
  SELECT '原料出库操作',m_outbound,1,NULL,NULL,'1','0','F','1','0','ink:issue',NULL,CONCAT('0,',ink_parent,',',raw_group,',',m_outbound),'1',0,'ink-raw',NOW(),'dev-20261216-007：油墨原料出库写操作'
  WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE parent_id=m_outbound AND perms='ink:issue');
  SELECT menu_id INTO b_issue_out FROM sys_menu WHERE parent_id=m_outbound AND perms='ink:issue' ORDER BY menu_id LIMIT 1;

  INSERT INTO sys_menu(menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,ancestors,requires_auth,sort,create_by,create_time,remark)
  SELECT '原料盘点操作',m_stocktake,1,NULL,NULL,'1','0','F','1','0','ink:issue',NULL,CONCAT('0,',ink_parent,',',raw_group,',',m_stocktake),'1',0,'ink-raw',NOW(),'dev-20261216-007：油墨原料盘点写操作'
  WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE parent_id=m_stocktake AND perms='ink:issue');
  SELECT menu_id INTO b_issue_st FROM sys_menu WHERE parent_id=m_stocktake AND perms='ink:issue' ORDER BY menu_id LIMIT 1;

  -- 5) 角色补授：view 按现有 ink:view 角色；ink:edit 按钮按现有 ink:edit 角色；
  --    ink:issue（按钮 + 出库新建/编辑隐藏路由）按现有 ink:edit 角色（不含仅读的 INVENTORY 22-24）。
  INSERT INTO sys_role_menu(role_id,menu_id)
  SELECT DISTINCT rm.role_id,m.menu_id
  FROM sys_role_menu rm
  JOIN sys_menu src ON src.menu_id=rm.menu_id AND src.perms='ink:view'
  JOIN sys_menu m ON m.menu_id IN (raw_group,m_material,m_stock,m_transaction,m_outbound,m_stocktake)
  WHERE NOT EXISTS (SELECT 1 FROM sys_role_menu existing WHERE existing.role_id=rm.role_id AND existing.menu_id=m.menu_id);

  INSERT INTO sys_role_menu(role_id,menu_id)
  SELECT DISTINCT rm.role_id,m.menu_id
  FROM sys_role_menu rm
  JOIN sys_menu src ON src.menu_id=rm.menu_id AND src.perms='ink:edit'
  JOIN sys_menu m ON m.menu_id IN (b_edit,b_issue_out,b_issue_st,m_out_create,m_out_edit)
  WHERE NOT EXISTS (SELECT 1 FROM sys_role_menu existing WHERE existing.role_id=rm.role_id AND existing.menu_id=m.menu_id);
END$$
DELIMITER ;
CALL jjx_ink_raw_menu_525();
DROP PROCEDURE jjx_ink_raw_menu_525;
