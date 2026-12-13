# 销售订单客户回签与生产门禁（dev-20261212-018）

任务：dev-20261212-018。2026-12-13，本地 Windows 环境执行，数据库使用本机 MySQL root；此前 WSL 环境的运行结果不作为本次验收。

## 实现口径

- 客户回签登记在 `sales_order_customer_receipt` 只追加表，精确引用一版冻结确认书和一份附件，保存确认方式、客户确认人、确认时间、备注、附件 SHA-256、操作人与时间。迁移 496 同步权限与清理归属；用户手工备份 `jjx_erp_db_backup_20261213-1227.sql` 后应用。
- 后端在同一事务内锁订单、校验已审核状态、最新确认书、冻结快照 SHA-256、当前逐明细结论 ID、回签附件归属与 SHA-256，再写回签记录、逐明细客户确认事实、订单已确认状态和确认字段。`order.confirmed` 在提交后发布。
- 生成生产计划要求订单已确认且有回签记录，不再执行客户确认；销售关联工单开工也要求回签。工单全部取消后，有回签记录的订单退回已确认，可重新生成计划。订单编辑服务端只允许草稿或已驳回，防止审核后的 API 改写使冻结确认书失准。
- 旧客户确认接口移除。确认书工作台使用公共 `AttachmentUploader` 上传回签件，按版本列出回签历史；已确认、生产中、已发货、已完成订单仍可选择并重打冻结版本。先排产例外按用户本轮决定关闭。

## 查询归属

写模型使用订单聚合 `OrderMapper` 和回签事实 `CustomerReceiptRepository`，各自仅写所属单表。读模型 `CustomerReceiptQuery` 查询回签单表；确认书和附件查询沿用各自现有单表 Query。此次新增 SQL 不做跨聚合 JOIN。

## 验证与边界

- 本地 MySQL 账本版本 496，新表存在，回签查看/编辑权限存在，角色授权 5 条；模型基线闸通过（存量告警保留）。迁移脚本末尾首次因 Windows GBK 无法输出 `✓` 而提示复核失败，随后以 `PYTHONIOENCODING=utf-8` 单独重跑成功；SQL 执行、记账、归档均成功。
- 定向 Maven 测试 17/17：回签版本及附件归属反例、生产计划门禁、工单开工门禁、已审核订单禁止编辑。`check:status-enums` 新增 0 处，`check:docs`、`check:migration-collation` 通过。全项目 `vue-tsc --noEmit` 仍仅有现存 `src/components/product/ProductSpecDrawer.vue:513` 的 `severity` 类型错误。
- 当前运行中的后端尚未加载 018 代码；本地库仅有草稿销售订单，缺少已审核且齐套的正例。真实 API、页面、回签后生成计划及重打的端到端验收待后端由用户重启并备好正例后执行，不能把定向测试视为运行态验收。

## 接手复核（lead，2026-12-13 15:00）

原执行者于 11:58 开始后 3 小时无 `update_time` 变化，Owner 于 15:00 指派 lead 接手；卡保持进行中，执行人改为 lead，原开始时间保留。

复核发现环境分叉：本仓库当前运行的是 WSL 后端（`target/jjx-server-1.0.0.jar`，启动于 12:03，早于本卡提交）与 WSL MySQL；该库账本在接手时为 495，`sales_order_customer_receipt` 不存在，与上文“Windows 环境账本版本 496”不是同一实例。为避免运行库缺表，已用用户手工备份 `jjx-docs/sql/backups/jjx_erp_db_backup_20261213-1227.sql` 通过 `db-migrate` 对 WSL 库执行并记账迁移 496：账本版本 496，回签表存在（0 行），回签查看/编辑权限菜单 475/476 存在，角色授权 5 条与上文一致。

复跑定向测试：`CustomerReceiptServiceTest` 3、`ProductionOrderCustomerReceiptGateTest` 1、`OrderEditAfterApprovalGateTest` 1、`OrderProductionPlanWorkSpecTest` 12，合计 17/17 通过；`check:status-enums`、`check:docs`、`check:model-baseline`、`check:migration-collation` 通过。同时修正本卡改动后未同步的 `GeneratePlanDialog` 旧用例：原两条断言弹窗内上传并落定确认书的用例已不符合“确认书由工作台维护、生成计划只做回签前置”的口径，改为断言弹窗不再出现上传组件且直接调用生成计划，`orderSourceParity.spec.ts` 7/7 通过。`vue-tsc --noEmit` 在 3G 堆下仅剩既有 `ProductSpecDrawer.vue:513` 错误。运行中的后端仍未加载本卡代码，需用户重启后才有真实 API；浏览器、回签后生成计划及重打端到端仍未验。
