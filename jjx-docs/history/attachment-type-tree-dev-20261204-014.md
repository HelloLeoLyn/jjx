# 公共附件类型改自引用树（dev-20261204-014）

## 为什么改

现状：一级分类 `attachment_category` 与二级类型 `attachment_document_type` 都躺在通用字典表 `sys_dict_item` 里，父子关系写在 `ext_data.parent`、可用来源写在 `ext_data.sources`、BOM 的隐藏写在 `ext_data.hidden`；字典页靠 `dict_code` 特判维护。这不是"数据对不对"的问题，是处理方式本身把结构塞进了字符串。

实证风险（全部来自真实数据/代码）：

1）BOM 行的 `ext_data` 是 `{"hidden": true, "parent": "ENGINEERING_DOC", "sources": [...]}`，`hidden` 被工程图集与上传下拉使用；而字典页保存时把 `ext_data` 整段重写成 `{parent, sources}`（DictItemPanel.vue 旧实现），编辑一次就抹掉 hidden，BOM 会重新出现在上传类型下拉。
2）前端来源选项硬编码 9 项，后端白名单 20 项；库里 17 种来源在用，其中 8 种页面选不到（work_spec 被 20 个类型使用、purchase_invoice 5、quality_archive 4 等）。
3）一级分类停用后二级类型仍可保存，直到上传附件才报"一级资料分类不存在或已停用"。

用户决定：采纳"自引用一张表 + 一次把存储换掉"。

## 新模型

- `sys_attachment_type(type_id, parent_id, type_code, type_name, sort_order, is_active, hidden, ...)`：`parent_id` 为空即一级分类，自引用外键；`type_code` 唯一，沿用原 `item_key`。
- `sys_attachment_type_source(type_id, source_code)`：二级类型的可用来源，唯一键 `(type_id, source_code)`。
- 字典表不再承载附件类型；`hidden` 是列，不再是 JSON 键。

## 迁移 450

1）建两表（utf8mb4_unicode_ci，与 sys_dict_item 一致）。
2）回填：一级 6 条（含 1 条停用）、二级 58 条（含 1 条停用、1 条 hidden）、来源 301 行；`type_code` 原样保留，`sys_attachment` / `sys_attachment_ref` 不动。
3）两个字典的旧行 `deleted=1` 逻辑下线（不物理删除）。
4）菜单"基础配置(298) → 附件类型"，权限点 `system:attachment-type:view` / `:edit`；授权复制自"字典管理(61)"的既有角色（admin、SYSTEM）。

## 代码改动

后端：

1）新增实体/mapper/VO/DTO/控制器 `SysAttachmentTypeController`（`/system/attachment-type`：tree、sources、增、改、启停、删）。
2）`AttachmentDocumentTypeService` 重写为树读写：`list/tree/validate/supports/labelOf` + 维护；写入即校验（父级必须是一级分类且启用、来源必须命中 `AttachmentSourcePolicy` 白名单、二级至少一个来源）；删除只允许无子级且无 `sys_attachment_ref.document_type` 引用。
3）读路径改造 5 处：`AttachmentDisplayNameService.baseName`、`EngineeringImageQuery.documentTypes`、`ProductWorkSpecMapper.engineeringType/draftFiles`、`ProductCustomerDocumentService`；`EngineeringImageService` 的 hidden 解析同时兼容旧的 JSON `true` 与新的列值 1/0（否则 BOM 会重新出现在工程图集列表）。
4）`SysDictService` 删除 4 处附件字典特判；`SysDictController` 新增维护列表接口（本卡同时保留上一卡的分页改动）。

前端：

1）新增 `views/system/attachment-type/index.vue`：树表（一级分类展开二级类型）+ 来源勾选（选项由后端白名单下发）+ hidden 开关 + 启停/删除护栏。
2）`attachmentRef` 类型改为 `{code,name,parentCode,parentName,sources,hidden,isActive,sortOrder}`；`useAttachmentDocTypes`、`AttachmentCenter`、`AttachmentTypeSelect`、`useWorkSpecAttachmentSession`、`docset`、`engineeringImageType` 同步。
3）`DictItemPanel` 删除附件特判（两列、两个必填下拉、硬编码来源、整段重写 ext_data）。

## 验证

1）迁移在 scratch 库（复制四张表数据）跑通：6/58/301；分类+类型的名称/排序/状态/父级/hidden 行级差异 0；来源集合双向差异 0；二次执行幂等（64 行/301 行/1 菜单）。
2）后端：`mvn -DskipTests compile` 通过；`AttachmentDocumentTypeServiceTest` 15 项通过（JDK21）；上一卡 `SysDictItemManageQueryTest` 2 项通过。
3）前端：`vue-tsc --noEmit` 通过；`npm run build` 通过。
4）受影响的 spec：FilmDocumentTypes / AttachmentEvidenceTypeEdit / AttachmentDocList / ProductDocLedger 通过；`specDrawerViewOnly`(1 项) 与 `EngineeringDrawingLibrary`(4 项) 在 HEAD 上同样失败（临时 worktree 复跑确认），属 dev-20261204-004 既有债，非本卡引入。

## 部署顺序（本卡未执行）

1）用户手工生成全库备份（仓库规则：迁移前备份由用户做）。
2）`bash scripts/db-migrate.sh` 执行 450 并记账归档。
3）`mvn -DskipTests package` 重新打包后端。
4）重启后端（服务生命周期需当次明确授权）。

未执行原因：备份须用户手工完成；重启服务不能由实现过程自动顺带。

## 回滚（仅在尚未重启、确认要退回旧实现时使用）

迁移是"加法 + 逻辑下线"：新表独立、旧字典行只是 `deleted=1`。要退回旧实现，按相反顺序执行：

```sql
UPDATE sys_dict      SET deleted=0 WHERE dict_code IN ('attachment_category','attachment_document_type');
UPDATE sys_dict_item SET deleted=0 WHERE dict_code IN ('attachment_category','attachment_document_type');
DELETE rm FROM sys_role_menu rm JOIN sys_menu m ON m.menu_id=rm.menu_id
 WHERE m.path='attachment-type' OR m.perms='system:attachment-type:edit';
DELETE FROM sys_menu WHERE path='attachment-type' OR perms='system:attachment-type:edit';
DROP TABLE sys_attachment_type_source;
DROP TABLE sys_attachment_type;
```

记账回退不自动做：`sys_config` 里 `ops.schema.applied` 与 `ops.schema.file.450` 需人工删除对应记录，再回退代码提交。**迁移一旦执行，必须尽快重启后端**——运行中的旧包只读字典表，旧行下线后附件类型下拉会变空。

## 遗留

1）读接口字段已改变（`item_key/label/ext_data` → `code/name/parentCode/sources`），本仓消费方已全部改造；仓库外调用方需同步。
2）`sys_attachment_ref.document_type` 仍存编码字符串（历史行 4955 条），本次不做外键化。
3）字典页的 `attachment_category` / `attachment_document_type` 入口随旧行下线；若之后要恢复查看历史字典行，只能查库。
