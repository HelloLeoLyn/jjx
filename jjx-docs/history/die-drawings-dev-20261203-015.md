# 刀模图纸功能落地记录（附件来源 engineering_die / DIE_DRAWING）

- 任务：dev-20261202-012（实现）；dev-20261203-015（本记录补登）
- 日期：2026-12-03
- 结论：功能已落地并通过静态验证，但截至记录时**尚无真实图纸数据**，上传/下载/删除未做运行态验收。

## 1）背景与目标

刀模是设备台账（`engineering_die`，当前在册 12,134 条），需要能挂图纸（设计图/结构图等）。原有的“刀模图”只存在于产品文件库/产品版本文档集里，属于产品资料，不能替代台账侧图纸。本功能在**刀模台账**上增加独立的图纸抽屉，图上随刀模走，不随产品版本发布。

## 2）实现

1）附件来源注册：`AttachmentSourcePolicy` 新增来源 `engineering_die`，读权限 `engineering:die-resource:view`、写权限 `engineering:die-resource:edit`；存在性校验按 `die_id` / `die_no`（`del_flag='0'`）。

2）权限菜单：迁移 421 新增菜单「刀模图纸」（menu 449，父级 375，类型 F 按钮，perms `engineering:die-resource:edit`），授权角色与 `engineering:resource:edit` 一致（role 1/16/17/18）。幂等写法：按 perms 判重、按 (role_id, menu_id) 判重。

3）前端入口：`jjx-web/src/views/engineering/resource/index.vue` 刀模行「图纸」抽屉，支持上传、下载、删除；上传分类固定 `DIE_DRAWING`，文件名规则带 `DWD` 前缀（`components/product/drawingUploadRules.ts`）。

4）存储：附件本体落 `sys_attachment`（`biz_type='engineering_die'`），引用落 `sys_attachment_ref`（`source_type='engineering_die'`），与公共附件中心同一套引用模型，不新建表。

## 3）与产品侧“刀模图”的边界

| 维度 | 刀模台账图纸（本功能） | 产品侧刀模图 |
|---|---|---|
| 归属 | `engineering_die`（设备台账） | 产品文件库 / 产品版本文档集 |
| 分类 | `DIE_DRAWING`（附件二级类型） | 产品文件类别（刀模图/模具） |
| 生命周期 | 随刀模存在，停用/删除刀模不清理图纸 | 随产品版本发布与历史快照 |
| 是否随规范发布 | 否 | 是（进入 DOCSET） |

两条链路**不做自动同步**：产品侧图纸不会写入刀模台账，台账图纸也不会进入产品规范发布。

## 4）重做刀模不复制图纸

`actOnDie` 的 `REMAKE` 只做三件事：新建后继刀模、复制启用中的产品关联、把原刀模置为已重做并留痕（`engineering_resource_maintenance`）。**不复制附件与引用**。因此重做后的新刀模需要重新上传图纸，这是有意为之（新旧刀模图纸不能混用）。

## 5）验证与现状（截至 2026-12-03）

- 交付时验证（dev-20261202-012 记录）：`mvn clean compile` 0、`vue-tsc` 0、定向 Vitest 2/2、`check:status-enums` 新增 0、迁移 collation / docs / 表基线通过；迁移 421 已记账并归档。
- 数据现状：`sys_attachment` 中 `biz_type='engineering_die'` 的图纸 **0 条**，`sys_attachment_ref` 同来源 **0 条** —— 功能尚未实际使用。
- 遗留：后端需重启加载；上传/下载/删除未做浏览器运行态验收。
- 后续同页改动（012 在借总览、017 在借管控）未触碰图纸逻辑。

## 6）相关文件

- `jjx-server/src/main/java/com/jjx/system/service/AttachmentSourcePolicy.java`（来源与权限）
- `jjx-web/src/views/engineering/resource/index.vue`（图纸抽屉）
- `jjx-web/src/components/product/drawingUploadRules.ts`（DWD 前缀）
- `jjx-docs/sql/migrations/applied/421_engineering_die_drawing_menu.sql`（菜单 449）
- 关联任务：dev-20261202-012（实现）、dev-20261203-015（本记录）
