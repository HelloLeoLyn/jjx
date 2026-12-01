-- 菜单改名：消除「菲林拼版看着像制网版」的误会（任务码 dev-20261201-019）
-- 依据：sys_task dev-20261201-019 卡面——旧「菲林档案」(menu 92) → 「旧档案（待退役）」；
--       现「菲林拼版」(menu 445) → 「菲林档案」；「菲林片」(443)、「菲林图案」(444) 不动。
-- 范围：只 UPDATE sys_menu.menu_name 两行；不动 menu_id/path/component/perms/visible/status/ancestors，
--       sys_role_menu 不动，不改前端代码。
-- 幂等：WHERE 同时匹配 menu_id 与改名前的旧名；重复执行影响 0 行，不产生变化。

UPDATE sys_menu SET menu_name = '旧档案（待退役）' WHERE menu_id = 92 AND menu_name = '菲林档案';
UPDATE sys_menu SET menu_name = '菲林档案' WHERE menu_id = 445 AND menu_name = '菲林拼版';

SELECT menu_id, menu_name, path, component, perms, visible FROM sys_menu WHERE menu_id IN (92, 443, 444, 445) ORDER BY menu_id;
