-- 546_production_start_skip.sql
-- 任务码：dev-20261219-024
-- 目的：开工网版/刀模未通过时允许申请跳过，独立审核；保留每次申请与审核历史。
-- 影响：新增 production_start_skip 表、2 个按钮权限及角色授权；不改 production_order 等业务表。
-- 幂等：是（表/按钮/授权按存在性插入）。
-- 回滚：DROP TABLE production_start_skip；删除 perms 为 production:order:start:skip:apply/approve 的 sys_menu 行及 sys_role_menu 关联。
SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS production_start_skip (
  skip_id bigint NOT NULL AUTO_INCREMENT,
  order_id bigint NOT NULL,
  check_code varchar(16) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'SCREEN/DIE',
  reason varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
  status tinyint NOT NULL DEFAULT 0 COMMENT '0待审核/1通过/2驳回',
  applicant_id bigint DEFAULT NULL,
  applicant_name varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  apply_time datetime NOT NULL,
  approver_id bigint DEFAULT NULL,
  approver_name varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  approve_time datetime DEFAULT NULL,
  approve_remark varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  create_time datetime DEFAULT CURRENT_TIMESTAMP,
  update_time datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (skip_id),
  KEY idx_production_start_skip_order_check_status (order_id, check_code, status),
  KEY idx_production_start_skip_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='开工跳过前置条件审核';

-- 权限按钮：挂在「生产订单」菜单(45)下。
INSERT INTO sys_menu(menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,ancestors,route_name,requires_auth,create_by,create_time,update_by,update_time,remark)
SELECT '申请开工跳过',45,20,'','',1,0,'F','0','0','production:order:start:skip:apply','', '0,43,45',NULL,'1','migration-546',NOW(),'migration-546',NOW(),'网版/刀模未通过时申请跳过'
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms='production:order:start:skip:apply');

INSERT INTO sys_menu(menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,ancestors,route_name,requires_auth,create_by,create_time,update_by,update_time,remark)
SELECT '审核开工跳过',45,21,'','',1,0,'F','0','0','production:order:start:skip:approve','', '0,43,45',NULL,'1','migration-546',NOW(),'migration-546',NOW(),'审核网版/刀模跳过申请'
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms='production:order:start:skip:approve');

-- 申请权限：生产全权限/业务操作/管理员；审核权限：生产全权限/管理员（避免同一业务操作自审）。
INSERT INTO sys_role_menu(role_id,menu_id)
SELECT r.role_id,m.menu_id
FROM sys_role r JOIN sys_menu m ON m.perms='production:order:start:skip:apply'
WHERE r.role_id IN (1,28,29)
  AND NOT EXISTS (SELECT 1 FROM sys_role_menu rm WHERE rm.role_id=r.role_id AND rm.menu_id=m.menu_id);

INSERT INTO sys_role_menu(role_id,menu_id)
SELECT r.role_id,m.menu_id
FROM sys_role r JOIN sys_menu m ON m.perms='production:order:start:skip:approve'
WHERE r.role_id IN (1,28)
  AND NOT EXISTS (SELECT 1 FROM sys_role_menu rm WHERE rm.role_id=r.role_id AND rm.menu_id=m.menu_id);
