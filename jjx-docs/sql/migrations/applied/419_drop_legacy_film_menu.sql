-- 删除旧档案菜单 92，保留其权限点授权（任务码 dev-20261202-003）
-- 背景：菜单 92「旧档案（待退役）」已隐藏；用户要求现在删除该菜单数据。
-- 处理：92 的 6 个权限点（F 类型：edit/delete/submit/approve/reject/release）不能直接删——
--       它们承载 role 1/16/17/18 的 engineering:film:* 授权，删掉会让新三页的编辑按钮失去权限。
--       因此把 6 个权限点挂到新「菲林档案」(447) 下，再删 92 本身与它的角色授权。
-- 回滚：备份 + 账本；如需恢复，按本文件注释反向插入 92 并回挂 6 个权限点。

UPDATE sys_menu SET parent_id=447, ancestors='0,90,447' WHERE menu_id IN (269,270,271,272,273,274);

DELETE FROM sys_role_menu WHERE menu_id=92;

DELETE FROM sys_menu WHERE menu_id=92;

SELECT (SELECT COUNT(*) FROM sys_menu WHERE menu_id=92) AS legacy_menu,
       (SELECT COUNT(*) FROM sys_menu WHERE parent_id=447) AS film_record_children,
       (SELECT COUNT(*) FROM sys_role_menu WHERE menu_id IN (269,270,271,272,273,274)) AS perm_grants;
