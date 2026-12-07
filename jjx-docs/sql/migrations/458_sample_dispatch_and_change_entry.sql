-- dev-20261207-020：样品需求单派单（派给工程）与变更需求入口权限
-- 1) sales_sample_order 增加派单字段：只写被派人/派单人/派单时间，不改 sample_status（接单流程照旧）
-- 2) 菜单权限：派单 sales:sample:dispatch（挂 229 样品单管理）、发起变更需求 engineering:change:add（挂 466 变更需求）
-- 3) 角色授权：已拥有父菜单的角色自动获得对应按钮权限
-- 备份口径：属表结构变更，执行前由 owner 手工做一次全库备份（jjx-docs/sql/backups/，只留最新一份）

ALTER TABLE sales_sample_order
  ADD COLUMN dispatch_to_id BIGINT NULL COMMENT '被派单的工程人员ID' AFTER engineering_accept_time,
  ADD COLUMN dispatch_to_name VARCHAR(50) NULL COMMENT '被派单的工程人员姓名快照' AFTER dispatch_to_id,
  ADD COLUMN dispatch_by VARCHAR(50) NULL COMMENT '派单人' AFTER dispatch_to_name,
  ADD COLUMN dispatch_time DATETIME(3) NULL COMMENT '派单时间' AFTER dispatch_by,
  ADD KEY idx_sample_dispatch_to (dispatch_to_id);

INSERT INTO sys_menu(menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,ancestors,route_name,requires_auth,sort,create_by,update_by,remark)
VALUES
('派单',229,20,'','','1','0','F','0','0','sales:sample:dispatch',NULL,'0,229',NULL,'1',0,'mig-458','mig-458','dev-20261207-020 派单给工程人员'),
('发起变更需求',466,1,'','','1','0','F','0','0','engineering:change:add',NULL,'0,90,466',NULL,'1',0,'mig-458','mig-458','dev-20261207-020 被派人才可发起');

INSERT INTO sys_role_menu(role_id,menu_id)
SELECT DISTINCT rm.role_id, m.menu_id
FROM sys_role_menu rm
JOIN sys_menu m ON m.perms='sales:sample:dispatch' AND m.deleted=0
WHERE rm.menu_id=229;

INSERT INTO sys_role_menu(role_id,menu_id)
SELECT DISTINCT rm.role_id, m.menu_id
FROM sys_role_menu rm
JOIN sys_menu m ON m.perms='engineering:change:add' AND m.deleted=0
WHERE rm.menu_id=466;
