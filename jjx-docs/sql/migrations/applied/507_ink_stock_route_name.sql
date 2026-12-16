-- dev-20261213-019：修复油墨库存与即时库存同名Stock导致/ink/stock路由被覆盖。
-- risk: low；仅菜单配置，不修改库存数据/表结构/角色权限。
-- 当前库按Owner“修复”授权已做单行菜单配置修正；本文件供其他环境幂等补齐，尚未执行/记账。
SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;
UPDATE sys_menu child JOIN sys_menu parent ON parent.menu_id=child.parent_id
SET child.route_name='InkStock',child.update_by='Codex',child.update_time=NOW()
WHERE parent.parent_id=0 AND TRIM(BOTH '/' FROM parent.path)='ink'
  AND child.path='stock' AND child.component='views/ink/stock/index.vue'
  AND (child.route_name IS NULL OR child.route_name='' OR child.route_name='Stock');
