-- 旧三页菜单加“（旧）”标识（任务码 dev-20261202-003）
-- 用户口径：不隐藏旧页，只在菜单名后加旧标识，避免与新三页混淆（尤其两个「菲林档案」同名）。
-- 幂等：已带（旧）的不重复追加。

UPDATE sys_menu SET menu_name=CONCAT(menu_name,'（旧）')
 WHERE menu_id IN (443,444,445) AND menu_name NOT LIKE '%（旧）';

SELECT menu_id,menu_name,visible FROM sys_menu WHERE menu_id IN (443,444,445,446,447,448) ORDER BY menu_id;
