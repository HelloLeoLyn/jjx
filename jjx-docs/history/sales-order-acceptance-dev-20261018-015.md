# 销售订单对齐报价管理验收：用例基线对齐当前代码与四入口矩阵（dev-20261018-015）

状态：代码+测试级验收完成，真实库/浏览器未验
任务：dev-20261018-015（协调卡，用户 2026-12-04 授权按当前代码重做独立验收）
作者：lead｜日期：2026-12-04

## 结论

1）016～019 留下的 3 个前端 parity spec 与 2 个后端 parity 测试，在当前 dev（cbcc4df9）上原本是红的（前端 40 例 27 红、后端 35 例 11 红），原因不是业务功能失效，而是用例写在了 2026-10-18 的口径上，之后被 031/032/033/019-003/022-002/029-002/029-003 合法改写。
2）本轮把这些用例对齐到当前行为并全部跑绿：前端 3 个 spec 40/40、后端 2 个测试类 35/35；`vue-tsc --noEmit`、状态枚举门禁退出 0。
3）用例对齐过程中发现两处产品口径需要决策（样品转量产不写明细预计交期、产品附件中间弹窗入口不可达），本轮不改生产代码，只留证据。
4）证据边界：H2 + 组件级；真实业务 MySQL 事务、浏览器端到端、流水投影仍无痕迹（dev 库 sales_order 0 行、sales_order_product 0 行），需部署当前提交并造数后另做。

## 范围与方法

只改测试文件，不动生产代码：`jjx-web/src/views/sales/order/components/__tests__/{orderProductEntryParity,orderAttachmentParity,orderSourceParity}.spec.ts` 与 `jjx-server/src/test/java/com/jjx/sales/service/impl/{OrderProductEntryParity,OrderAttachmentParity}Test.java`。

对齐依据（按提交时间）：

1）dev-20261018-031/032/033：报价转订单原子转换、新建产品改走产品表单草稿、产品行附件入口与同单唯一校验。
2）dev-20261019-003/004 与 dev-20261022-002：产品行内联上传、订单/附件流水统一 `sales_order`、`sys_attachment_ref.source_oper_id`。
3）dev-20261029-002/003：交期单一真源，订单头交货日 = 明细预计交期最晚值，头字段只读。
4）dev-20260918 起产品编码强校验「客户简称-序号-结构4位」（如 `AA-001-MEOO`）。

## 结果

| 检查 | 命令 | 结果 |
|---|---|---|
| 前端三 spec | `vitest run orderProductEntryParity orderAttachmentParity orderSourceParity` | 3 文件 40 例全过 |
| 后端两测试 | `JAVA_HOME=…21 mvn -o -B -Dtest=OrderProductEntryParityTest,OrderAttachmentParityTest test` | 35 例全过（0 failure / 0 error） |
| 类型 | `vue-tsc --noEmit` | 退出 0 |
| 订单测试目录（追加修复后复跑） | `vitest run src/views/sales/order/components/__tests__/` | 11 文件 110 例全过 |
| 枚举门禁 | `node scripts/check-status-magic-values.mjs` | 退出 0（基线 99，新增 0） |

修复前后：前端 13 过 27 红 → 40 过；后端 24 过 11 红 → 35 过。

## 四入口覆盖矩阵（组件/H2 级）

| 入口 | 已有产品 | 新建产品 | 整单级附件 | 产品级附件 | 用例位置 |
|---|---|---|---|---|---|
| 路由新增 | 有 | 有 | 有（请求 productId/productCode 为空） | 有 | orderProductEntryParity 新增×已有/新建；orderAttachmentParity 整单级/产品级 |
| 路由编辑 | 有 | 有 | 有 | 有（失败保留、重试同请求） | 同上，编辑组 |
| 列表弹窗编辑 | 有 | 有 | — | — | orderProductEntryParity 弹窗编辑 |
| 报价转订单 | 有 | — | 有（走 convert 接口，失败保留表单） | 有（按产品级落到本单，trace 不串单） | orderSourceParity 报价转订单 |
| 样品转量产（路由/弹窗） | 有 | — | 有（convertSample 带 attachments） | — | orderProductEntryParity、orderSourceParity 样品转量产 |
| 列表「确认凭证」 | — | — | 有（row-save/batch-save、换行不串队列、保存附件立即建引用） | — | orderSourceParity 列表确认凭证 |
| 生成计划确认书 | — | — | 有（先落定再生成；失败不生成、保留队列） | — | orderSourceParity 生成计划 |

反例覆盖：产品切换/移除后旧产品待保存附件不静默降级；同单重复产品拦截；跨客户/未知产品拒绝；附件缺资料类型不提交；保存失败保留草稿与待保存队列。

## 用例基线更新明细

1）交期：明细 fixture 补 `estimatedDeliveryDate`；「清空唯一一行预计交期」由“可保存”改为“被拦”（当前契约），并新增“另起一行带日期后可保存、原行按空值提交”的断言。
2）产品编码：新建产品用例改用结构化编码（`AA-001-MEOO` 等），断言与后端归一化一致。
3）附件入口：删除已移除的「上传归属下拉」定位；产品行改为按 ownership（`product:<id>`）定位内联上传，按钮文案「附件（N）」；整单级上传入口按当前实现归属列表「确认凭证」弹窗，原“表单内整单上传”用例改写为“按行固定归属、点击只触发上传、不打开中间弹窗、不独立落定”。
4）后端：H2 表按实体补列（`source_oper_id` 等，避免手抄漏列）；订单/附件流水断言改为 `sales_order`（dev-20261022-003 口径）；新产品编码改为结构化编码。

## 验收发现（未改生产代码，需决策）

1）样品转量产交期（已修复，2026-12-04 同日追加）：修复前 `OrderForm.prefillFromSample` 造行时不带 `estimatedDeliveryDate`，而 dev-20261029-003 后头交货日只认明细最晚值，转化页必须逐行手填日期才能保存，样品单自带的 `deliveryDate` 被丢弃。现改为把样品单交货日回填到每一行 `estimatedDeliveryDate`（无值时为 null），并同步三处用例断言“回填后可直接保存”。
2）产品附件中间弹窗入口不可达：`OrderForm` 里打开产品附件弹窗的按钮已被注释，`openProductAttachments` 只剩死代码；表单内产品级只能上传，看不到/移不掉已保存的产品附件。是否保留该入口需决策。
3）四子卡流程性遗留：016 提交 `8b17ae0f` 改了白名单外的 `SampleOrderServiceImpl.java`（9 行）；2026-11-24 提交 `d89e5dae` 信息为 `mc`、无任务码并混入 5 个无关文件。均未在本轮处理。

## 证据边界与遗留

1）本轮只证明组件/H2 层契约；不证明真实业务库事务、浏览器交互、库存/流水投影。
2）dev 库当前 `sales_order` 0 行、`sales_order_product` 0 行、`sys_oper_log` 35 行且无 order/sales_order 类型，真实流水证据需部署当前提交、授权造数后另做。
3）本机默认 JDK 25 与 pom 目标 21 不符，直接 `mvn test` 会全量 Mockito 报错；复跑须显式指定 JDK 21。

## 复跑命令

```bash
cd jjx-web && node_modules/.bin/vitest run \
  src/views/sales/order/components/__tests__/orderProductEntryParity.spec.ts \
  src/views/sales/order/components/__tests__/orderAttachmentParity.spec.ts \
  src/views/sales/order/components/__tests__/orderSourceParity.spec.ts
cd jjx-server && JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 \
  mvn -o -B -Dtest=OrderProductEntryParityTest,OrderAttachmentParityTest test
```
