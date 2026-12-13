# 工程工作项：规范准备与工程出图统一任务层

任务：dev-20261213-002；2026-12-13。依赖 dev-20261213-001（作业规范已收口工程域）。

## 目标与边界

建立工程任务层：`SPEC_PREP` 以产品为主体，承接作业规范准备需求；`DRAWING` 仍按订单明细派发，承接新出图与工厂确认图。任务只承载需求、派工、催办与复评，作业规范版本仍是唯一交付物；不在任务行复制规范内容，不新增订单齐套字段，商务审核不依赖任务。

## 数据模型（迁移 498）

1）`engineering_work_item`：任务头。字段含类型、状态、产品、订单明细（DRAWING）、工程组/负责人、期望日期、规范版本、确认事实、附件、催办/重试痕迹、关闭原因与 `reopen_from_id`；生成列 `active_key` + 唯一键保证同产品一条待处理 `SPEC_PREP`、同明细一条待处理 `DRAWING`。
2）`engineering_work_item_demand`：需求行。记录订单/明细、确认事实、规范版本、工程指纹、客户版本/变化项、复评结果与关闭原因；`UNIQUE(work_item_id,order_item_id)`。
3）旧 `sales_order_drawing_task` 数据按 `DRAWING` 迁入，迁移存储过程核对新旧数量一致后才 `DROP TABLE`；本库旧表 0 行，迁移后已删除旧表。
4）菜单 472/473/474 原地改名改权限（`engineering:work-item:view/edit/manage`），menu_id 与 `sys_role_menu` 授权保留。

## 派发与完成

1）`OrderStatusServiceImpl.approveOrder` 提交同事务派发：逐明细检查有效已发布规范；无规范时按产品建/复用一条 `SPEC_PREP` 并挂 demand（同单一产品两明细只一条任务、两条 demand）；有规范且结论为新出图、处于待出图时建 `DRAWING`。
2）`OrderConfirmationService.decide` 先失效该明细未完成 `DRAWING`，结论仍为新出图且订单已过审核时补派；无规范时派 `SPEC_PREP`，不派 `DRAWING`。
3）订单取消：`DRAWING` 置失效；`SPEC_PREP` 只关闭该订单 demand，仍有其他订单需求时任务保留。
4）出图完成：上传工厂确认图后调用 `POST /engineering/work-items/{id}/complete`，校验任务/明细/附件归属、确认事实版本与工程指纹，同事务写 `IMAGE_READY` 并关任务。
5）规范发布：`ProductWorkSpecVersionService.approve` 在事务提交后触发 `EngineeringWorkItemPublishHook`，复评该产品 `SPEC_PREP`；明细绑定本次/任一已发布版本且确认 flow 为 READY/CUSTOMER_CONFIRMED 时关闭 demand 并完成任务，flow 为 WAITING_DRAWING 时转 `DRAWING`。失败写 `retry_count/last_error`，定时任务每 5 分钟补跑；幂等。
6）责任矩阵：先按产品类别得 `CAT:<类别ID>`，无类别回退工艺路线首道工序 `PROC:<工序编码>`，再回退 `ENGINEERING`；`sys_config` 键 `engineering.work-item.owner.<groupKey>`（或 `.default`）落人，无人时进组队列，主管可改派。

## 接口与页面

- 新接口：`GET /engineering/work-items`、`GET /{id}`、`POST /{id}/complete|urge|reassign|withdraw|reopen`、`POST /orders/{orderId}/items/{itemId}`（人工发起）。
- 旧 `/sales/orders/drawing-tasks*` 与 `sales_order_drawing_task` 代码已删除；确认书工作台改用 `workItemApi`，出图任务页改为工程任务页（类型/状态/逾期/组队列/改派/催办/详情 demand）。
- 前端新增 `api/engineering/workItem.ts`、`types/engineering/workItem.ts`、`enums/engineering/WorkItemEnum.ts`，页面 `views/engineering/work-item/index.vue`。

## 验证

- 迁移 498 已执行并归档，账本 498；旧表迁移数量核对通过后删除；`sys_menu` 472/473/474 已改。
- 后端定向：`mvn -o test -Dtest=EngineeringWorkItemServiceTest,OrderConfirmationServiceTest` 通过；覆盖同产品两明细一条 SPEC_PREP+两条 demand、无规范拒绝 DRAWING、发布绑定后复评关闭、出图完成回写、取消失效、改派/催办/逾期查询、重复派发幂等。
- 前端定向：`workItem.spec.ts` 9 例通过；`orderConfirmation.spec.ts` 5 例通过。
- 门禁：`check:model-baseline`、`check:migration-collation`、`check:status-enums` 通过；`vue-tsc` 仅既有 `ProductSpecDrawer.vue:513` 错误。
- 未验证：服务未启停，浏览器实点、登录后权限快照、真实库并发与 5 分钟定时补跑未运行态验证。

## 遗留

1）后端需重启后新接口与新任务表生效；用户重新登录刷新权限。
2）责任矩阵目前用 `sys_config` 键维护，未做专用配置页；组键规则见上，后续可补管理界面。
3）`SPEC_PREP` 在正常 017/018 门禁下不会被触发（审核前已要求有效规范）；本卡保留该路径用于无规范补单/人工发起与后续门禁调整，未改 017/018 门禁。
4）旧历史文档与备份仍含 `sales_order_drawing_task` 文字，属审计记录。
