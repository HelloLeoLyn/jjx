# 销售订单审核集成确认图适用性判定

任务：dev-20261212-015；2026-12-12。确认书流程第2卡，依赖第1卡（dev-20261212-014）。

## 本卡范围

订单草稿由销售逐明细申报客户版本与变化说明；提交审核时系统按明细给出首次确认、发生变化、可沿用历史、待人工判断四种建议，关键字段不全时阻断提交；审核界面完成沿用历史、新出图、无需确认三种正式结论；审核通过时后端再次校验，直接调接口不能绕过。图片尚未出具（待出图）不阻止商务审核，无需确认必须填写原因并由独立权限批准。

## 实现

1）草稿申报：迁移493给 `sales_order_product` 增加 `customer_version`、`change_description` 两列（可空，不回填）。实体/DTO/VO 与订单表单产品行同步，新增、编辑、样品转量产都随明细保存。
2）提交门禁：`OrderConfirmationService.submitCheck` 逐明细复用 `assess` 规则，返回 `canSubmit/blockers/items`；`requireSubmittable` 在 `submitReview`、`resubmit` 事务内调用，缺客户版本、有效发布规范或完整工程快照直接抛业务异常。新增 `GET /sales/orders/{orderId}/confirmation/submit-check`。
3）审核门禁：`requireAuditReady` 要求每条明细都有对当前工程基准有效的结论；`UNDECIDED`、`WAITING_APPROVAL` 阻断审核通过，`WAITING_DRAWING` 放行。`approveOrder` 在更新状态前调用。
4）审核结论：`OrderConfirmationService.decide` 优先使用草稿申报，历史订单申报为空时兼容原调用；`summary` 返回逐明细产品信息、建议、当前结论与流程状态。审核界面新增 `OrderConfirmationPanel`，可选择沿用历史（分页历史基准）、新出图、无需确认（原因必填），待特批时由具 `sales:order:confirmation:waive` 权限者批准。
5）权限：迁移493登记按钮 `sales:order:confirmation:waive`，不向任何角色静默授权，由 Owner 指定审批角色。
6）前端提交页：`ValidationDialog` 展示逐明细建议与阻断项，`canSubmit` 为 false 时禁用「确认提交审核」；审核页在通过前自动保存结论，失败不提交审核结果。

## 关键取舍

- 待出图不阻断商务审核，以免工程出图未完成时订单无法审核；审核只要求结论有效，不要求图片已齐套。
- 客户版本/变化说明属于草稿申报字段，不是确认事实；正式结论仍只写 `sales_order_confirmation`（014，只增不改）。
- 历史基准仍只来自 `CUSTOMER_CONFIRMED`，本卡不提前把已审核订单或工程上传图当作客户确认。

## 验证

- 后端定向：`OrderConfirmationServiceTest` H2 21 个用例（新增提交门禁、审核门禁、重复明细跨驳回重提 3 个），以及 `JJX_ORDER_CONFIRMATION_MYSQL=1` 真实 MySQL TEMPORARY 表模式，均通过。
- 前端定向：新增 `orderConfirmation.spec.ts` 5 个用例；`orderReviewEntry.spec.ts` 9 个；订单表单回归 `orderProductEntryParity`、`orderSourceParity`、`orderAttachmentParity`、`quotationOrderDraft` 共 44 个，全部通过。
- 门禁：`check:status-enums` 通过；迁移493已执行并归档，账本版本493。
- `vue-tsc --noEmit` 仍报 2 处与本次无关的既有错误（`ProductSpecDrawer.vue`、`OrderTableActions.vue`），本次改动文件无新增错误。浏览器与服务运行态未验。

## 遗留

- 016 工程任务与工厂图片归属、017 确认书工作台、018 客户回签与生产门禁仍待实施。
- `sales:order:confirmation:waive` 未授权任何角色，需 Owner 指定后免确认特批才可用。
- 迁移前使用仓库内最新手工备份 `jjx_erp_db_backup_20261212-1031.sql`；该备份早于492，492仅新增空表，493为可空列，未回填数据。
