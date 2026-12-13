-- dev-20261213-005；依赖499油墨管理父级，只写文件，不执行。
-- 按path找父级；缺父级SIGNAL停止，禁止创建第二套油墨目录。
-- 幂等新增色号子菜单及继承父菜单角色授权，不修改ink_batch结构、不导入静态参考色卡。
DELIMITER $$
DROP PROCEDURE IF EXISTS jjx_ink_color_menu_500$$
CREATE PROCEDURE jjx_ink_color_menu_500()
BEGIN
  DECLARE parent BIGINT;
  SELECT MIN(menu_id) INTO parent FROM sys_menu WHERE parent_id=0 AND TRIM(BOTH '/' FROM path)='ink';
  IF parent IS NULL THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='请先执行499油墨管理菜单迁移'; END IF;
  INSERT INTO sys_menu(menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,ancestors,route_name,requires_auth,sort,create_by,create_time,remark)
  SELECT '色号',parent,20,'color','views/ink/color/index.vue','1','0','C','0','0','ink:view','Brush',CONCAT('0,',parent),'InkColor','1',20,'Codex',NOW(),'dev-20261213-005'
  WHERE NOT EXISTS(SELECT 1 FROM sys_menu WHERE parent_id=parent AND path='color');
  INSERT INTO sys_role_menu(role_id,menu_id)
  SELECT r.role_id,m.menu_id FROM sys_role_menu r JOIN sys_menu m ON m.parent_id=parent AND m.path='color'
  WHERE r.menu_id=parent AND NOT EXISTS(SELECT 1 FROM sys_role_menu existing WHERE existing.role_id=r.role_id AND existing.menu_id=m.menu_id);
END$$
DELIMITER ;
CALL jjx_ink_color_menu_500();
DROP PROCEDURE jjx_ink_color_menu_500;
