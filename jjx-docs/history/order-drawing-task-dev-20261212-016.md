# 工程确认图需求任务与工厂图片归属闭环

任务：dev-20261212-016；2026-12-12。确认书流程第 3 卡，依赖第 1 卡（dev-20261212-014 确认子流程）与第 2 卡（dev-20261212-015 审核集成）。

## 本卡范围

订单审核结论为「新出图」的明细，在审核通过时按明细幂等派发工程出图任务，任务带订单、orderItemId、产品、作业规范版本、变化项、历史参考与期望时间；同一明细未完成任务只允许一条。工程人员从任务进入上传工厂确认图，图片归属自动锁定到该订单明细；完成时在同一个事务写确认事实 `IMAGE_READY`，订单确认齐套随事实推导。作业规范里的标准确认图只作模板，不能当作本单图片。验收覆盖错单错产品防护、催办、撤回与失效重开。

## 实现

1）新表 `sales_order_drawing_task`（迁移 494）：任务行只增不改，状态 `PENDING/DONE/WITHDRAWN/INVALID`；生成列 `active_item_id`（PENDING 时等于 order_item_id，其余为 NULL）+ 唯一键 `uk_drawing_task_active` 兜底并发重复发起；存派发依据 `confirmation_record_id` 与 `basis_hash`，完成时逐项复核，不存第二份齐套状态。
2）派发：`OrderStatusServiceImpl.approveOrder` 在状态更新后调用 `dispatchForApprovedOrder`，只处理 `WAITING_DRAWING + NEW_DRAWING` 明细，锁明细后复核最新确认事实；派发失败随审核事务回滚（避免审核已过但无人出图）。
3）改判与取消：`OrderConfirmationService.decide` 先失效该明细未完成任务再按新结论处理（订单已过审核且仍为新出图时自动补派）；订单取消时未完成任务置失效，取消主流程不受影响。
4）完成：`OrderDrawingTaskService.complete` 锁任务与明细，校验任务/明细/附件归属（`order_confirmation_item` 来源、BOUND、图片、SHA-256、明细ID）、任务依据仍是当前确认事实且工程指纹/规范版本/客户版本未变，再调用 `OrderConfirmationService.confirmOrderImage`（MANDATORY，同事务）写 `IMAGE_READY`，最后关任务。基准/结论变化时把任务置 `INVALID` 并返回原因（不抛异常回滚失效结果），由页面提示重新发起。
5）催办/撤回/重开：催办走通用催办服务，工程角色（`engineering:all`、`engineering:ops`）收站内信并累计 `urge_count`；撤回仅待出图且必须写原因；重开按当前确认事实新建任务，旧任务保留并记 `reopen_from_task_id`。人工发起入口（017 用）要求最新结论为新出图且当前未齐套。
6）附件来源：`AttachmentSourcePolicy` 新增 `order_confirmation_item`（来源 ID = sales_order_product.id），写权限 `sales:order:confirmation:drawing:edit`、读 `:view`；上传仍走通用附件接口，文件进入文件管理，完成后的图片由确认事实硬引用保护。
7）权限与页面：迁移 494 登记「出图任务」菜单（工程管理）及按钮 `drawing:edit` / `drawing:manage`；view 授予工程与销售角色，edit 授予工程角色，manage 授予销售角色。前端新增 `views/engineering/drawing-task/index.vue`，按状态给动作，上传对话框锁定订单/明细并展示变化项与规范版本。

## 建表准入说明

按 CONVENTIONS §15.2 同时满足：独立生命周期与状态机、被 017 确认书工作台引用、明细 1:N 历史与「未完成唯一」库级约束、需要独立页面与按钮权限、无法用订单主状态/`sys_task` 待办/确认事实表承载（确认事实只存结论与图片，不存任务状态、催办次数、撤回/失效原因）。已在 `scripts/model-baseline.json` 的 `approvedNewTables` 登记任务码、日期与提案链接，并在 `jjx-docs/sql/00_clean_test_data.sql` 登记清理归属（销售段 TRUNCATE，附件随 `order_confirmation_item` 清理）。

## 查询与事务

写 SQL 在 `OrderDrawingTaskRepository`（锁订单明细与任务行，状态流转用参数传入枚举名）；读 SQL 在 `OrderDrawingTaskQuery`（列表固定 3 表：任务 + 订单 + 明细，规范版本号与历史标签用批量 IN 组装，不继续跨聚合 JOIN）。生成器只依赖仓储/查询，避免与出图任务服务形成循环依赖。

## 验证

- 后端定向：`OrderDrawingTaskServiceTest` H2 13 个用例，覆盖派发字段与幂等、只派新出图、分页筛选、完成回写 `IMAGE_READY`、他明细图片/标准规范图/非图片拒绝、撤回后不能完成且可再发起、工程基准变化置失效并重开、改判失效、催办计数与仅待出图可催、完成权限、重开关联旧任务。
- 回归：`OrderConfirmationServiceTest` 21 个用例（其中 MySQL 模式 1 个按环境跳过）全过。
- 前端：`drawingTask.spec.ts` 6 个用例（状态动作、上传后完成、失效提示、已出图动作、撤回/重开调用、无权限收起）。
- 门禁：`check-model-baseline.sh` 通过（当前 166 张表，批准例外在库）；迁移 494 已执行并归档，账本 494；文件指纹已记账。
- 未验证：浏览器实际页面与服务运行态；MySQL 真实库并发（唯一键已单独实测重复 PENDING 报 1062）；017/018 接入未实施。

## 执行说明

本机 Windows 环境无 `flock`，`scripts/db-migrate.sh --yes` 无法执行；迁移 494 通过 mysql 单文件执行（幂等 DDL + 判重 INSERT），记账按脚本同口径写入 `ops.schema.applied` / `ops.schema.version` / `ops.schema.file.494` 后同名归档到 `applied/`。最新手工全库备份为 `jjx_erp_db_backup_20261212-2054_before-commit-20261212.sql`（本次只新增表与菜单权限，未回填业务数据）。

## 遗留

- 017 确认书工作台展示逐明细工程任务时可直接用 `GET /sales/orders/drawing-tasks?orderId=` 与人工发起接口；本卡未接前端订单页。
- 出图任务未生成通用待办（`sys_task`）；如需「我的待办」直达，可在 017 接入时按 `source_event` 增加跳转，不改变本表为唯一状态源。
- `sales:order:confirmation:drawing:*` 授权按迁移 494 的角色清单落地；如需调整审批角色，由 Owner 在用户管理里改授权。
