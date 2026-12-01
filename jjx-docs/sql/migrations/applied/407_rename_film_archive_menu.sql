-- 旧「菲林管理」改名「菲林档案」（dev-20261201-003）
-- 背景：菲林片/菲林图案/菲林拼版三个新入口已挂到 90 工程管理（迁移 406），
--       菜单 92 保留为旧版整页入口，改名以区分「新建拼版」与「历史档案」。
-- 幂等：只在当前名仍为「菲林管理」时改，重复执行无副作用。
UPDATE sys_menu
   SET menu_name='菲林档案', update_by='admin', update_time=NOW()
 WHERE menu_id=92 AND menu_name='菲林管理';

SELECT menu_id,parent_id,menu_name,path,component FROM sys_menu WHERE menu_id=92;
