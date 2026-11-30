-- dev-20261130-008：菲林/网版/刀模移回工程管理，删除工艺资源目录。
-- risk: high（菜单及消息跳转配置订正；不涉及业务数据）
-- 前置：用户当日手工全库备份排除hr_employee，经scripts/db-migrate.sh执行。
-- 保留所有页面ID、组件、路由名、启停状态和操作权限；网版作业一并迁出。
-- 回退：从备份恢复sys_menu的370及本次菜单父级/ancestors/order_num、
-- sys_role_menu的370与本次补授90、sys_event_config的旧jump_path；不恢复业务表。
SET NAMES utf8mb4;
START TRANSACTION;

-- 页面保持原有相对路径，目录移除后成为/engineering/{film,screen,die,print-resources}。
UPDATE sys_menu
SET parent_id=90, ancestors='0,90',
    order_num=CASE menu_id WHEN 92 THEN 6 WHEN 374 THEN 7 WHEN 375 THEN 8 WHEN 441 THEN 10 ELSE order_num END,
    update_by='Codex', update_time=NOW()
WHERE parent_id=370 AND menu_id IN (92,374,375,441,371,372,373);

-- 后代按钮同步祖先链；历史NULL祖先的刀模导入按钮一并补齐。
UPDATE sys_menu SET ancestors=REPLACE(ancestors,'0,90,370','0,90'),
    update_by='Codex',update_time=NOW()
WHERE FIND_IN_SET('370',ancestors)>0;
UPDATE sys_menu SET ancestors='0,90,375',update_by='Codex',update_time=NOW()
WHERE parent_id=375 AND ancestors IS NULL;

-- 只补父目录可见性；子页面和按钮授权保持原样，不扩大功能授权。
INSERT IGNORE INTO sys_role_menu(role_id,menu_id)
SELECT DISTINCT role_id,90 FROM sys_role_menu
WHERE menu_id IN (92,374,375,441,371,372,373);
DELETE FROM sys_role_menu WHERE menu_id=370;
DELETE FROM sys_menu WHERE menu_id=370;

-- 新消息使用新路径，查询参数原样保留；历史消息由前端兼容旧路径。
UPDATE sys_event_config
SET jump_path=REPLACE(jump_path,'/engineering/resource/','/engineering/'),update_time=NOW()
WHERE jump_path REGEXP '^/engineering/resource/(film|screen|die|print-resources)([?#]|$)';
COMMIT;
