# 订单交接与工程任务测试数据准备（dev-20261213-012）

任务：dev-20261213-012。本文只准备 011 用例所需的数据与账号，不执行 011 的业务用例，不代表验收通过。环境：当前唯一 dev 库 `jjx_erp_db`（无独立测试库），后端运行版本在本卡完成时仍为 2026-12-13 16:43 启动的旧包；执行 011 前必须重启加载 001—003、015 代码。

## 测试账号

统一初始密码 `Test@123456`（bcrypt），仅 dev 库使用；测试结束按清理脚本停用，不借现有员工账号。

| 账号 | user_id | 角色 | 用途 |
|---|---:|---|---|
| qa_sales | 185 | SALES 业务操作 | 提交、交接确认、重提 |
| qa_audit | 186 | SALES 审核员 | 审核通过/驳回 |
| qa_eng | 187 | ENGINEERING 业务操作 | 工程规范、工程任务处理 |
| qa_mgr | 188 | ENGINEERING 全权限 | 改派、催办、管理 |
| qa_receipt | 189 | SALES 业务操作 | 客户回签 |
| qa_none | 190 | 无角色 | 无权限反例 |
| qa_waive | 191 | TEST-QA-WAIVE | 仅订单查看 + 免确认审批 |

`TEST-QA-WAIVE`（role_id 37）为专用测试角色，只授菜单 16（销售订单查看）与 471（`sales:order:confirmation:waive`），未授任何现有生产角色。七个账号实测登录均 HTTP 200；qa_waive 权限含 waive，qa_eng/qa_mgr 含 `engineering:work-item:edit`，qa_none 无业务角色。

## 测试数据

规范：产品 1（YL-001-SEOO）新增 `TEST-V1`（product_work_spec_version.id=1，PUBLISHED）及 DOCSET_JSON（content_hash bc2ae4e7…6761）。

| 订单号 | order_id | 状态 | 明细 | 用途 |
|---|---:|---:|---|---|
| TEST-EMPTY-01 | 2 | 1 草稿 | 3=产品1无规范、4=产品2无规范 | 零资料提交/审核 |
| TEST-MIX-01 | 3 | 1 草稿 | 6=产品1绑定 TEST-V1、7=产品2无规范 | 混合规范状态 |
| TEST-DUP-01 | 4 | 1 草稿 | 9/18=产品1两行、10=产品2 | 同产品重复明细 |
| TEST-REJECT-01 | 5 | 5 已驳回 | 12=产品1、13=产品2 | 驳回后重提 |
| TEST-CANCEL-01 | 6 | 1 草稿 | 15=产品1、16=产品2 | 取消订单 |

五张测试单的销售负责人已改为 qa_sales（185），避免“只能提交本人订单”拦截；原单 SO261213001（order_id=1）未改动。交付文件：`scripts/test-fixtures/order-handover-fixture-012.sql`（幂等，可重复执行）与 `scripts/test-fixtures/order-handover-cleanup-012.sql`（手工执行）。

## 011 执行口径补充

1）015 已暂停客户版本/变化说明：订单表单不再显示两列，交接页不再显示客户版本、不再因“客户版本未申报”阻断。011 中涉及该字段的 B/C 组步骤跳过客户版本填写与断言；确认书/审核域仍保留 014 的判断，执行到该处按实际页面记录，不擅自改 014。
2）按 Owner 选择 A，故障注入与并发用例标“自动化覆盖”，手工验收不执行：TC-WORK-004、TC-WORK-006、TC-SAMPLE-003、TC-RECEIPT-003；对应自动化在 `EngineeringWorkItemServiceTest`、`OrderWorkItemDispatchServiceTest`、`OrderHandoverSampleServiceTest` 等。
3）执行前先做版本检查：后端 jar 时间、健康检查、登录后菜单；未重启只记“阻塞：运行版本未加载”。

## 验证与边界

已完成：测试账号/角色创建并逐个登录验证；TEST-V1 规范与 DOCSET 落库；五张测试订单及明细落库并核对归属、重复行、混合绑定；幂等 fixture 脚本可重复执行。
未完成：011 的 53 条业务用例未执行；后端未重启，交接/派发/打样新逻辑未在运行态验证；清理脚本未执行。测试数据只在本 dev 库，清理前不得当作生产数据。

## 清理

1）先跑 `order-handover-cleanup-012.sql` 顶部查询，确认五张测试单的确认书/回签/工程任务计数均为 0；任一非 0 停止物理删除，改用页面取消/撤回，保留事实。
2）脚本会停用 qa_* 账号、删除测试角色和 TEST-V1 规范，再删除测试订单与明细；只允许在 dev 库执行。
3）原单 SO261213001 不在清理范围；清理后按 011 的 Q2—Q9 复核无残留。
