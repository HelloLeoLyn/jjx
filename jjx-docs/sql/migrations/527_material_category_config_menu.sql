-- dev-20261216-015：物料管理(428) 配置入口合并——分类/属性模板/命名与规格三个 C 菜单合并为一个「品类配置」路由页。
-- 编号说明（2026-12-16 只读复核）：sys_config.ops.schema.applied 最大号 = 526、migrations 目录（含 applied/）最大号 = 526，故取 527；执行前须用 `bash scripts/db-migrate.sh --status` 复核，若账本/目录已增长则顺延。
-- 口径：
--   ① 428 下新增 C「品类配置」：path=category-config、component=views/inventory/material/category-config.vue、
--      perms=inventory:category:list、route_name=MaterialCategoryConfig、order_num=2、icon=Setting；
--   ② 新菜单下新增 F「维护品类配置」perms=inventory:category:edit，承接原属性模板/命名与规格菜单行的编辑权限；
--   ③ 给迁移前拥有 429/430/431 任一菜单的角色补授新菜单 + 编辑按钮；
--   ④ 删除旧菜单 429/430/431 及其 sys_role_menu 授权（旧页面组件文件保留，供新页复用；不改后端接口、不改业务表）。
-- 幂等：新菜单按 parent_id=428+path、按钮按 parent_id+perms、授权按 (role_id,menu_id)、旧菜单按精确 menu_id+组件路径先判定后操作；可重复执行。
-- 执行纪律：本卡仅写 SQL 并在临时库 dry-run 验证，不执行到 jjx_erp_db；正式执行由 Owner 手工全库备份（排除 hr_employee）后走
--   bash scripts/db-migrate.sh 527_material_category_config_menu.sql --yes --task dev-20261216-015 --backup <手工全库备份.sql>
-- 回滚（手工）：删除新菜单下的 F 按钮与新 C 菜单及其 sys_role_menu 授权；按 317 口径恢复旧 429/430/431 菜单并补授原角色。
-- risk: high（写 sys_menu / sys_role_menu，属权限迁移；执行前必须手工全库备份，排除 hr_employee）

SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

START TRANSACTION;

-- 1) 新 C 菜单「品类配置」（仅当父目录 428 存在且尚无同 path 菜单时创建）
INSERT INTO sys_menu(menu_name,parent_id,order_num,path,component,query,is_frame,is_cache,menu_type,visible,status,perms,icon,ancestors,route_name,requires_auth,redirect,sort,create_by,create_time,update_by,update_time,remark)
SELECT '品类配置',428,2,'category-config','views/inventory/material/category-config.vue',NULL,'1','0','C','0','0','inventory:category:list','Setting','0,18,428','MaterialCategoryConfig','1',NULL,2,'mig-527',NOW(),'mig-527',NOW(),'dev-20261216-015：品类配置（分类/属性模板/命名与规格合并入口）'
FROM DUAL
WHERE EXISTS (SELECT 1 FROM sys_menu WHERE menu_id=428)
  AND NOT EXISTS (SELECT 1 FROM sys_menu WHERE parent_id=428 AND path='category-config');
SET @config_menu := (SELECT menu_id FROM sys_menu WHERE parent_id=428 AND path='category-config' ORDER BY menu_id LIMIT 1);

-- 2) F 按钮「维护品类配置」
INSERT INTO sys_menu(menu_name,parent_id,order_num,path,component,query,is_frame,is_cache,menu_type,visible,status,perms,icon,ancestors,route_name,requires_auth,redirect,sort,create_by,create_time,update_by,update_time,remark)
SELECT '维护品类配置',@config_menu,1,NULL,NULL,NULL,'1','0','F','1','0','inventory:category:edit',NULL,CONCAT('0,18,428,',@config_menu),NULL,'1',NULL,0,'mig-527',NOW(),'mig-527',NOW(),'dev-20261216-015：品类配置编辑权限（原属性模板/命名与规格入口）'
FROM DUAL
WHERE @config_menu IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM sys_menu WHERE parent_id=@config_menu AND menu_type='F' AND perms='inventory:category:edit');
SET @edit_button := (SELECT menu_id FROM sys_menu WHERE parent_id=@config_menu AND menu_type='F' AND perms='inventory:category:edit' ORDER BY menu_id LIMIT 1);

-- 3) 授权：原拥有 429/430/431 任一个的角色获得新菜单与编辑按钮
INSERT INTO sys_role_menu(role_id,menu_id)
SELECT DISTINCT old_grant.role_id, target.menu_id
FROM sys_role_menu old_grant
JOIN (SELECT @config_menu AS menu_id UNION ALL SELECT @edit_button) target ON target.menu_id IS NOT NULL
WHERE old_grant.menu_id IN (429,430,431)
  AND NOT EXISTS (
    SELECT 1 FROM sys_role_menu existing
     WHERE existing.role_id=old_grant.role_id AND existing.menu_id=target.menu_id
  );

-- 4) 删除旧 429/430/431 的授权与菜单（组件路径精确匹配，避免误删同号的其他菜单）
DELETE rm FROM sys_role_menu rm
JOIN sys_menu old_menu ON old_menu.menu_id=rm.menu_id
WHERE old_menu.menu_id IN (429,430,431)
  AND old_menu.parent_id=428
  AND old_menu.menu_type='C'
  AND old_menu.component IN ('views/inventory/material/category.vue','views/inventory/material/attribute-template.vue','views/inventory/material/naming-rule.vue');

DELETE FROM sys_menu
WHERE menu_id IN (429,430,431)
  AND parent_id=428
  AND menu_type='C'
  AND component IN ('views/inventory/material/category.vue','views/inventory/material/attribute-template.vue','views/inventory/material/naming-rule.vue');

COMMIT;

-- 执行后只读验收（临时库/正式库相同）：
-- SELECT menu_id,menu_name,parent_id,order_num,path,component,menu_type,perms,icon,route_name,visible,status
--   FROM sys_menu WHERE menu_id IN (429,430,431) OR parent_id=428 ORDER BY order_num,menu_id;
--   期望：429/430/431 不存在；新增「品类配置」parent=428 order=2 path=category-config route_name=MaterialCategoryConfig
--         perms=inventory:category:list；其下有 F「维护品类配置」perms=inventory:category:edit。
-- SELECT rm.role_id,GROUP_CONCAT(CONCAT(m.menu_id,':',m.perms) ORDER BY m.menu_id)
--   FROM sys_role_menu rm JOIN sys_menu m ON m.menu_id=rm.menu_id
--  WHERE rm.role_id IN (1,22,23,24) AND m.perms IN ('inventory:category:list','inventory:category:edit')
--  GROUP BY rm.role_id;
--   期望：角色 1/22/23/24 均同时拥有新菜单(inventory:category:list)与编辑按钮(inventory:category:edit)。
