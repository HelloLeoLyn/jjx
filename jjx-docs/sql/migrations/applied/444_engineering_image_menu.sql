-- 444_engineering_image_menu.sql
-- 任务：dev-20261204-004
-- 目的：新增「工程图片」菜单（工程管理下）、菲林样式图二级类型；不改表结构、不动业务数据。
-- 幂等：菜单按 parent_id+path 判重，授权按 (role_id,menu_id) 判重，字典按 item_key 判重。
-- risk: low
INSERT INTO sys_menu
  (menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,create_by,create_time)
SELECT '工程图片',90,6,'images','views/engineering/images/index.vue',1,0,'C','0','0','engineering:drawing:view','Picture','admin',NOW()
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE parent_id=90 AND path='images');

INSERT INTO sys_role_menu (role_id,menu_id)
SELECT rm.role_id,m.menu_id
FROM sys_role_menu rm
JOIN sys_menu m ON m.parent_id=90 AND m.path='images'
WHERE rm.menu_id=411
  AND NOT EXISTS (SELECT 1 FROM sys_role_menu x WHERE x.role_id=rm.role_id AND x.menu_id=m.menu_id);

INSERT INTO sys_dict_item
  (dict_code,item_key,item_value,label,remark,sort_order,is_active,ext_data,deleted,tenant_id)
SELECT 'attachment_document_type','FILM_STYLE_IMAGE','FILM_STYLE_IMAGE','菲林样式图',
       '工程图片库：菲林样式图（dev-20261204-004）',37,1,
       JSON_OBJECT('parent','ENGINEERING_DOC','sources',JSON_ARRAY('film-style')),0,1
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM sys_dict_item WHERE dict_code='attachment_document_type' AND item_key='FILM_STYLE_IMAGE' AND deleted=0);
