# 工程作业规范收口为工程域主数据（dev-20261213-001）

- 任务码：dev-20261213-001
- 日期：2026-12-13
- 结论：菜单 407 改名「工程作业规范」并移到工程管理（90），权限统一为 `engineering:work-spec:*`；源码 67 处旧权限码引用全部替换；迁移 497 已执行并归档。
- 运行态未验：服务未启停，用户重新登录及列表/详情/发布/打印/角色 403 需在重启后复验。

## 目标与边界

把原先挂在产品管理下的「产品作业规范」收口为工程域主数据：改名、移菜单、统一权限前缀，不改作业规范版本、DOCSET 生成、订单/确认流程和表名 `product_work_spec_*`。菜单号 407/405/406/418 不变，`sys_role_menu` 按 menu_id 保留，不补授、不回收、不保留旧权限码别名。

## 权限映射

| 旧权限码 | 新权限码 | 菜单 |
|---|---|---|
| product:spec:view | engineering:work-spec:view | 407 |
| engineering:spec:view | engineering:work-spec:view | 代码内 OR 条件并入 407 同一权限 |
| engineering:spec:edit | engineering:work-spec:edit | 405 |
| engineering:spec:export | engineering:work-spec:export | 406 |
| product:work-spec:publish | engineering:work-spec:publish | 418 |

迁移前后 `sys_role_menu` 授权行数不变：407=6、405=4、406=3、418=6；旧权限持有角色与新权限持有角色一一对应（admin / product:all·ops·review / engineering:all·ops）。

## 数据库

迁移文件：`jjx-docs/sql/migrations/applied/497_engineering_work_spec_menu_permissions.sql`，执行命令：

```bash
bash scripts/db-migrate.sh jjx-docs/sql/migrations/497_engineering_work_spec_menu_permissions.sql --yes --task dev-20261213-001
```

- 使用当日手工全库备份 `jjx-docs/sql/backups/jjx_erp_db_backup_20261213-1227.sql`（SHA256 802c8a78…），脚本校验 163 张表且不含 `hr_employee`。
- 迁移只更新 `sys_menu` 4 行：407 的 name/parent_id/path/perms/ancestors，405/406/418 的 perms/ancestors；不写 `sys_role_menu`。
- 执行后核对：407=`工程作业规范`/parent=90/path=work-spec/perms=`engineering:work-spec:view`；405/406/418 ancestors=`0,90,407`；账本 `ops.schema.version`=497。
- 回滚语句附在迁移 SQL 注释中；若权限迁移导致角色不可用，按卡要求回滚并保留旧码，报告角色/菜单/报错。

## 代码改动

后端 5 个文件：`ProductWorkSpecController`、`ProductWorkSpecVersionController`、`AttachmentAccessService`、`InventoryOutboundController`、`EngineeringImageController`。原 `product:spec:view` 与 `engineering:spec:view` 的 OR 判断合并为单一 `engineering:work-spec:view`；编辑/发布/导出分别换新码，业务逻辑未改。

前端 18 个源文件（含 5 个测试）：权限判断、抽屉/详情标题、路由跳转和打印入口同步。

- 页面标题：抽屉「工程作业规范 - 产品编码」、详情「工程作业规范详情」、打印页 meta「工程作业规范文档集预览」。
- 路由跳转：`/product/spec` 与 `/engineering/product-spec` → `/engineering/work-spec`（工程图集、菲林中心产品页及测试）。
- 打印入口：`/print/product-spec/:productId` → `/print/work-spec/:productId`（预览、生产订单动作及测试）。

刻意保留：操作日志模块名「产品作业规范」（`TraceService` 历史过滤与既有 `operation_log` 数据依赖该字符串）、DOCSET 打印页内标题、附件来源枚举标签、表名与接口路径 `/product/{id}/work-spec`，避免改动历史流水和文档生成。

## 验证

| 项 | 结果 |
|---|---|
| `mvn -o -q -DskipTests compile` | 通过 |
| `npm run check:status-enums` | 通过（存量 99，新增 0） |
| `npm run check:migration-collation` | 通过（扫描 1 个待办迁移，430 为既有草稿） |
| `npm run check:model-baseline` | 通过（168 张表，基线 143） |
| `npx vue-tsc --noEmit` | 1 个既有无关错误 `ProductSpecDrawer.vue:513`（git diff 未改该行；HEAD worktree 复跑同样报错） |
| 定向 vitest（6 个相关 spec） | 5 个通过 69 例；`product-spec/__tests__/index.spec.ts` 在 HEAD worktree 同样因 `vue-router` mock 缺 `createRouter` 失败，属既有问题 |
| 旧权限码 grep | `jjx-server/src` + `jjx-web/src` = 0；全仓 67 处源码引用已全部替换 |

未验证：服务未启停，登录后菜单渲染、列表/详情/发布/打印、销售/工程/审核角色 403 均未运行态复验；仅静态核对 role_menu 授权。

## 遗留

1）用户重新登录刷新权限快照；后端代码需重启后生效（本任务未启停服务）。
2）历史 `migrations/applied/263`、`267` 及 design/history 文档保留旧权限码，属不可改执行记录；「全仓为 0」按源码口径核对。
3）操作日志模块名、DOCSET 内页标题、附件来源标签仍显示「产品作业规范」，按“不改 DOCSET/历史流水”约束保留，后续如要统一需单独立项。
