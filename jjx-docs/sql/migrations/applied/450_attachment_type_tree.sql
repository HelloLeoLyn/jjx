-- 450_attachment_type_tree.sql
-- 任务：dev-20261204-014
-- 目的：公共附件一级/二级类型从「sys_dict_item + ext_data JSON + 页面按 dictCode 特判」改为自引用树表：
--       一级分类 parent_id 为空，二级类型挂在 parent_id 下；可用来源独立成关联表；hidden 变普通列。
--       历史附件仍按同一个 type_code 关联（原 item_key 原样保留），sys_attachment / sys_attachment_ref 不动。
-- 数据：一级 6 条（含 1 条停用）、二级 58 条（含 1 条停用、1 条 hidden）、来源组合 301 行。
-- 幂等：建表 IF NOT EXISTS；回填按 type_code 唯一键判重且不覆盖已存在行；菜单/授权按 parent_id+path、
--       role_id+menu_id 判重；字典旧行按 deleted=0 条件重复执行无副作用。
-- risk: high（建表 + 全量回填 + 字典行逻辑下线 + 菜单/授权）。执行前必须有用户手工生成的全库备份。

CREATE TABLE IF NOT EXISTS sys_attachment_type (
  type_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '类型ID',
  parent_id BIGINT NULL COMMENT '上级分类ID；NULL=一级分类',
  type_code VARCHAR(100) NOT NULL COMMENT '编码（历史附件按此关联，不可改）',
  type_name VARCHAR(100) NOT NULL COMMENT '名称',
  sort_order INT NOT NULL DEFAULT 0 COMMENT '排序',
  is_active TINYINT NOT NULL DEFAULT 1 COMMENT '是否启用：1/0',
  hidden TINYINT NOT NULL DEFAULT 0 COMMENT '1=不在上传类型下拉中展示',
  remark VARCHAR(500) NULL COMMENT '备注',
  create_by VARCHAR(64) NULL COMMENT '创建者',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  update_by VARCHAR(64) NULL COMMENT '更新者',
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  deleted TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除：1=已删除',
  tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '租户ID',
  PRIMARY KEY (type_id),
  UNIQUE KEY uk_attachment_type_code (type_code),
  KEY idx_attachment_type_parent (parent_id, sort_order),
  CONSTRAINT fk_attachment_type_parent FOREIGN KEY (parent_id) REFERENCES sys_attachment_type (type_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='公共附件类型树（一级分类/二级类型）';

CREATE TABLE IF NOT EXISTS sys_attachment_type_source (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  type_id BIGINT NOT NULL COMMENT '二级类型ID',
  source_code VARCHAR(64) NOT NULL COMMENT '可用来源编码（AttachmentSourcePolicy 白名单）',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_attachment_type_source (type_id, source_code),
  KEY idx_attachment_type_source_code (source_code),
  CONSTRAINT fk_attachment_type_source_type FOREIGN KEY (type_id) REFERENCES sys_attachment_type (type_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='公共附件类型可用来源';

-- 1) 一级分类：parent_id 为空
INSERT INTO sys_attachment_type (parent_id, type_code, type_name, sort_order, is_active, hidden,
                                 create_by, create_time, update_by, update_time)
SELECT NULL,
       i.item_key,
       COALESCE(NULLIF(i.label, ''), NULLIF(i.item_value, ''), i.item_key),
       COALESCE(i.sort_order, 0),
       IF(i.is_active = 1, 1, 0),
       0,
       'mig-450', NOW(), 'mig-450', NOW()
  FROM sys_dict_item i
 WHERE i.dict_code = 'attachment_category' AND i.deleted = 0
ON DUPLICATE KEY UPDATE type_code = VALUES(type_code);

-- 2) 二级类型：parent_id 指向 ext_data.parent 对应的一级分类；hidden 进列
INSERT INTO sys_attachment_type (parent_id, type_code, type_name, sort_order, is_active, hidden,
                                 create_by, create_time, update_by, update_time)
SELECT p.type_id,
       i.item_key,
       COALESCE(NULLIF(i.label, ''), NULLIF(i.item_value, ''), i.item_key),
       COALESCE(i.sort_order, 0),
       IF(i.is_active = 1, 1, 0),
       IF(JSON_UNQUOTE(JSON_EXTRACT(i.ext_data, '$.hidden')) = 'true', 1, 0),
       'mig-450', NOW(), 'mig-450', NOW()
  FROM sys_dict_item i
  LEFT JOIN sys_attachment_type p
         ON p.type_code = JSON_UNQUOTE(JSON_EXTRACT(i.ext_data, '$.parent'))
        AND p.parent_id IS NULL AND p.deleted = 0
 WHERE i.dict_code = 'attachment_document_type' AND i.deleted = 0
ON DUPLICATE KEY UPDATE type_code = VALUES(type_code);

-- 3) 可用来源：ext_data.sources 数组展开成关联行
INSERT INTO sys_attachment_type_source (type_id, source_code, create_time)
SELECT t.type_id, jt.src, NOW()
  FROM sys_dict_item i
  JOIN sys_attachment_type t ON t.type_code = i.item_key AND t.deleted = 0
  JOIN JSON_TABLE(i.ext_data, '$.sources[*]' COLUMNS (src VARCHAR(64) PATH '$')) jt
 WHERE i.dict_code = 'attachment_document_type' AND i.deleted = 0
ON DUPLICATE KEY UPDATE source_code = VALUES(source_code);

-- 4) 字典旧行逻辑下线（保留历史行，不物理删除）：字典页不再出现这两个字典
UPDATE sys_dict_item
   SET deleted = 1, update_time = NOW()
 WHERE dict_code IN ('attachment_category', 'attachment_document_type') AND deleted = 0;

UPDATE sys_dict
   SET deleted = 1, update_time = NOW()
 WHERE dict_code IN ('attachment_category', 'attachment_document_type') AND deleted = 0;

-- 5) 菜单：基础配置(298) → 附件类型；权限点 system:attachment-type:view / :edit
INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, menu_type, perms, icon,
                      status, visible, create_by, create_time, update_by, update_time, remark)
SELECT '附件类型', 298, 6, 'attachment-type', 'views/system/attachment-type/index.vue', 'C',
       'system:attachment-type:view', 'Files', 0, 0, 'mig-450', NOW(), 'mig-450', NOW(),
       'dev-20261204-014 公共附件一级/二级类型树维护'
 WHERE EXISTS (SELECT 1 FROM sys_menu WHERE menu_id = 298)
   AND NOT EXISTS (SELECT 1 FROM sys_menu WHERE parent_id = 298 AND path = 'attachment-type');

SET @atype := (SELECT menu_id FROM sys_menu WHERE parent_id = 298 AND path = 'attachment-type' LIMIT 1);

INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, menu_type, perms, icon,
                      status, visible, create_by, create_time, update_by, update_time, remark)
SELECT '编辑附件类型', @atype, 1, '', NULL, 'F', 'system:attachment-type:edit', NULL, 0, 0,
       'mig-450', NOW(), 'mig-450', NOW(), 'dev-20261204-014 新增/修改/启停/删除附件类型'
 WHERE @atype IS NOT NULL
   AND NOT EXISTS (SELECT 1 FROM sys_menu WHERE parent_id = @atype AND perms = 'system:attachment-type:edit');

-- 授权复制自「字典管理」(61)：同一基础配置域的既有角色，不硬编码 role_id
INSERT INTO sys_role_menu (role_id, menu_id)
SELECT DISTINCT rm.role_id, m.menu_id
  FROM sys_role_menu rm
  JOIN sys_menu m ON m.menu_id = @atype
                  OR (m.parent_id = @atype AND m.perms = 'system:attachment-type:edit')
 WHERE rm.menu_id = 61
   AND @atype IS NOT NULL
   AND NOT EXISTS (SELECT 1 FROM sys_role_menu x WHERE x.role_id = rm.role_id AND x.menu_id = m.menu_id);
