# 订单交接确认：商务流程不再被工程资料阻断

任务：dev-20261213-003；2026-12-13。依赖 002 工程工作项。

## 目标与结果

商务提交/审核不再要求每条明细已有有效作业规范或确认结论；提交页由「订单验证」改为「订单交接确认」，把规范准备、打样、承接组/人和期望时间一次展示并派下去。确认书生成（017 requireReady）、客户回签、生成生产计划、工单开工（018）门禁保持不变。

## 迁移与编号

- 任务书原写迁移 499，但 499/500 已被 ink 任务使用（账本 500），501 为其他任务待办文件；本卡顺延执行 **502_order_handover.sql**，已记账归档，账本 502。
- `sales_order_product.need_sample`：0 不需要/1 需打样/2 已生成样品单/-1 生成失败待重试。
- `sales_order.handover_note`（交接说明）、`sales_order.sample_create_error`（打样生成失败原因，可重试）。
- `sys_config.sales.order.handover.new-gates=true`：默认新逻辑；false 时保留旧 017/018 门禁只读分支至 2026-12-31，到期删除。

## 后端

1）`OrderStatusServiceImpl.submitReview/resubmit/approveOrder` 在开关为 true 时不再调用 `requireSubmittable` / `requireAuditReady`；开关 false 时保留旧分支。商务只校验客户、产品、数量、单价、交期、客户版本（交接预览列出真错）。
2）新增 `OrderHandoverService`/`OrderHandoverController`：`GET /sales/orders/{id}/handover` 返回商务错误、逐明细规范状态（已有可用/需制定/需变更）、打样建议、承接组/人、期望日期与派发摘要；`PUT` 保存 need_sample/交接说明；`POST /handover/sample-retry` 重试失败打样。
3）审核通过事务提交后触发 `OrderHandoverSampleService.createPending`：按 need_sample=1 调现有 `ISampleOrderService.createBatchFromSalesOrder`；独立 `REQUIRES_NEW` 事务，失败不回滚审核，写 need_sample=-1 + sample_create_error，页面可重试；成功写 need_sample=2。
4）任务派发继续走 002 的 `EngineeringWorkItemDispatcher`，同产品重复明细仍只建一条 SPEC_PREP；未新建任务模型/任务表。
5）`OrderConfirmationService` 的 requireSubmittable/requireAuditReady 保留为旧开关分支，未删除（与任务书 A「删除」冲突，以双轨保留至 2026-12-31 为准，到期同开关一起删除）。

## 前端

1）`ValidationDialog` 改为「订单交接确认」：移除验证耗时/错误警告计数/BOM/工艺路线表；只列商务真错；逐明细展示规范状态、系统打样建议、承接组/人、期望时间；底部显示“审核通过后将派发：工程规范 N 条、打样 M 条”；按钮不因工程资料置灰。
2）`OrderConfirmationPanel`：缺工程资料显示“待工程资料，不影响商务审核”，审核模式不再把 UNDECIDED 当阻断；`saveDecisions(partial)` 支持只保存已有结论。
3）`ReviewDialog`：审核通过前只保存已有结论，缺资料明细不再强制保存/阻断。
4）`confirm-print`：已审核未回签订单逐明细增加「补录结论」，沿用现有 decide；回签后不开放改结论。

## 验证

- 后端定向：`mvn -o test -Dtest=OrderHandoverSampleServiceTest,OrderConfirmationServiceTest,EngineeringWorkItemServiceTest` → 29 例，0 失败，1 跳过，BUILD SUCCESS；`mvn -o -q -DskipTests compile` 通过。
- 前端定向：handoverDialog 4 例、orderReviewEntry 9 例、orderConfirmation 5 例、orderSourceParity 7 例 → 25 例全过。
- 门禁：check:status-enums / check:docs / check:model-baseline / check:migration-collation 通过；vue-tsc 仅既有 `ProductSpecDrawer.vue:513` 错误。
- 未验证：服务未重启，零资料订单真实提交/审核、确认书兜底、打样真实创建、失败重试、回签后生成生产计划均未运行态验证。

## 返工（2026-12-13）

- 问题：原实现把 `EngineeringWorkItemDispatcher.dispatchForApprovedOrder` 放在审核事务内，派发异常会回滚审核，违反“工程资料不卡商务”。
- 修复：新增 `OrderWorkItemDispatchService.dispatchAfterApproval`（`REQUIRES_NEW` 内重读 summary 后调 002 Dispatcher，保持 MANDATORY）；审核通过改为 `registerWorkItemDispatch` 在事务提交后执行，外层 catch 只日志、不回滚审核。派发失败写 `sales_order.work_item_dispatch_error`（独立事务写，截断 480），成功清空。
- 迁移：原写 503，但 `503_ink_ledger.sql` 被其他在制任务占用，顺延执行 **504_order_work_item_dispatch_error.sql**，已归档，账本 504。
- 接口：新增 `POST /sales/orders/{orderId}/handover/work-item-retry`（`engineering:work-item:manage` 或 `sales:order:approve` OR），内部调 `dispatchAfterApproval`；已有任务由 002 唯一键/幂等逻辑复用，不重复建。
- 页面：交接确认页与订单详情显示“工程任务派发失败：原因”和「重试派发」；成功后刷新消失。
- 测试：`OrderWorkItemDispatchServiceTest`（成功清错/失败写错并抛出）2 例；前端 handoverDialog 5 例。干净 HEAD worktree 定向后端 4 类 31 例（0 失败/1 跳过）、前端 21 例通过。

## 遗留

1）后端需重启、用户重新登录后生效；`sales.order.handover.new-gates` 默认 true，回滚只需改 false（旧分支保留至 2026-12-31）。
2）打样数量当前按 1 件生成；如业务要求按订单数量打样，需另定口径。
3）`sample_create_error` 只保留最近一次失败原因；重试入口在交接页，订单详情可见字段。
4）旧 `requireSubmittable/requireAuditReady` 方法及测试随双轨保留，到期删除。
