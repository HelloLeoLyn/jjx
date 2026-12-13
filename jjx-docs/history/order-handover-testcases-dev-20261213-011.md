# 订单交接、工程任务与确认书全链路测试用例

任务码：dev-20261213-011。本文仅定义可执行测试，不代表已执行或已通过；截至 2026-12-13，001—003、014—018 的任务记录均注明服务运行态或浏览器端到端尚未完成，执行属于后续独立任务。

## 1. 范围、口径与实现差异

- 覆盖 dev-20261213-001（工程作业规范）、002（工程任务）、003（订单交接确认）与 dev-20261212-014—018（确认基准、审核判定、出图、确认书、回签/排产）。
- 当前页面原名：`工程管理 / 工程作业规范`、`工程管理 / 工程任务`、销售订单行操作 `提交审核`、弹窗 `订单交接确认`、按钮 `仅保存`/`保存并提交审核`/`重试派发`/`重试生成`，确认书页为 `确认书工作台`，按钮 `生成确认书版本`/`预览打印当前版本`/`上传客户回签件`。
- 与任务描述的差异：旧“出图任务”已统一为“工程任务”；交接页规范状态实际为“需制定/需变更/已有可用”；工程资料为零或未齐套只展示状态，不阻断商务提交/审核；DRAWING 只在已有已发布规范且结论为 `NEW_DRAWING` 时派发，否则先派产品级 `SPEC_PREP`。
- 状态口径：订单 `1草稿/2待审核/3审核中/4已审核/5已驳回/6已确认/7生产中/8已发货/9已完成/10已取消`；工程任务 `PENDING/DONE/INVALID`，类型 `SPEC_PREP/DRAWING`；需求 `PENDING/CLOSED`。

## 2. 覆盖矩阵

| 分组 | 任务卡 | 用例数 | P0 | 负例 |
|---|---|---:|---:|---:|
| A 权限与菜单 | 001 | 5 | 3 | 3 |
| B 订单交接确认页 | 003 | 8 | 3 | 2 |
| C 提交与审核 | 003 | 5 | 3 | 2 |
| D 工程任务派发 | 002/003 | 7 | 5 | 4 |
| E 规范发布与复评 | 001/002 | 5 | 2 | 2 |
| F 出图 | 002/016 | 5 | 3 | 3 |
| G 打样 | 003 | 4 | 2 | 2 |
| H 确认书 | 017 | 4 | 2 | 1 |
| I 回签与排产 | 018 | 6 | 4 | 4 |
| J 回归与双轨 | 001—003/017/018 | 4 | 2 | 2 |
| **合计** |  | **53** | **29** | **25（47.2%）** |

## 3. 前置数据与账号

1）账号（重登录后使用，禁止临时加超级权限）：`U-SALES` 销售，仅订单查看/新增/编辑/提交；`U-AUDIT` 审核，含 `sales:order:approve`；`U-ENG` 工程，含 `engineering:work-spec:view/edit/publish` 与 `engineering:work-item:view/edit`；`U-MGR` 工程主管，另含 `engineering:work-item:manage`；`U-WAIVE` 含 `sales:order:confirmation:waive`；`U-RECEIPT` 含 `sales:order:confirmation:receipt:edit`；`U-NONE` 不含上述业务权限；`U-ADMIN` 超级管理员只用于菜单完整性对照。

2）产品/规范：`P-NONE` 无已发布规范；`P-OLD` 绑定非最新或失效规范；`P-READY` 绑定有效已发布规范；`P-SAME` 在同一订单有两条明细；`P-SHARED` 同时出现在两张订单。规范准备工作态另备可发布版本 `WS-DRAFT`。

3）订单：`O-DRAFT-EMPTY` 商务字段完整、零工程资料；`O-DRAFT-BAD` 缺客户/交期/客户版本等；`O-MIX` 包含 P-NONE/P-OLD/P-READY；`O-DUP` 含 P-SAME 两行；`O-A/O-B` 均含 P-SHARED；`O-REJECT` 可走驳回重提；`O-CANCEL` 可取消；`O-RECEIPT` 可生成两版确认书。执行者记录实际 `order_id/item_id/product_id/version_id`。

4）附件：PNG/JPG/WEBP 正常图 `IMG-OK`（≤10MB）、相同内容副本、错误归属图 `IMG-WRONG`、已失效图 `IMG-INVALID`、客户回签件 `RECEIPT-OK`；执行前记录附件服务返回的 SHA-256，不以文件名代替哈希。

5）开关与环境：记录 `sales.order.handover.new-gates` 当前值；测试旧分支须在隔离环境由配置管理员切换，不提供改库脚本。所有 P0 在完成后端重启、前端刷新并让账号重登录的环境执行。

## 4. 只读 SQL 证据模板

以下 SQL 只查询；执行时将 `:order_id` 等占位符替换为本轮数据，禁止拼接 UPDATE/DELETE/INSERT。

```sql
-- Q1 菜单/权限/角色
SELECT menu_id,parent_id,menu_name,path,perms,status,visible FROM sys_menu WHERE menu_id IN (405,406,407,418,472,473,474,475,476) ORDER BY menu_id;
SELECT r.role_key,m.menu_id,m.perms FROM sys_role r JOIN sys_role_menu rm ON rm.role_id=r.role_id JOIN sys_menu m ON m.menu_id=rm.menu_id WHERE r.role_key IN (:role_keys) ORDER BY r.role_key,m.menu_id;
-- Q2 订单及交接字段
SELECT order_id,order_no,order_status,handover_note,work_item_dispatch_error,sample_create_error FROM sales_order WHERE order_id=:order_id;
SELECT id,order_id,product_id,product_code,work_spec_version_id,customer_version,need_sample FROM sales_order_product WHERE order_id=:order_id ORDER BY id;
-- Q3 规范版本
SELECT id,product_id,version_no,status,deleted FROM product_work_spec_version WHERE product_id=:product_id ORDER BY id;
-- Q4 工程任务与需求
SELECT id,item_type,status,product_id,order_id,order_item_id,spec_version_id,attachment_id,close_reason,reopen_from_id FROM engineering_work_item WHERE product_id=:product_id ORDER BY id;
SELECT id,work_item_id,order_id,order_item_id,confirmation_record_id,status,close_reason FROM engineering_work_item_demand WHERE work_item_id=:work_item_id ORDER BY id;
-- Q5 确认事实（实际列名以当前迁移/SHOW COLUMNS结果为准）
SELECT * FROM sales_order_confirmation WHERE order_id=:order_id ORDER BY id;
-- Q6 确认书版本/回签
SELECT id,order_id,version_no,sha256,create_by,create_time FROM sales_order_confirmation_document WHERE order_id=:order_id ORDER BY version_no;
SELECT id,order_id,document_id,document_version_no,attachment_id,attachment_sha256,create_by,create_time FROM sales_order_customer_receipt WHERE order_id=:order_id ORDER BY id;
-- Q7 附件归属与哈希
SELECT r.id,r.source_type,r.source_id,r.attachment_id,r.ref_state,r.deleted,a.sha256,a.upload_state FROM sys_attachment_ref r JOIN sys_attachment a ON a.id=r.attachment_id WHERE r.attachment_id=:attachment_id;
-- Q8 样品单/生产计划
SELECT sample_order_id,order_id,source_type,product_id,product_code,sample_status FROM sales_sample_order WHERE order_id=:order_id ORDER BY sample_order_id;
SELECT order_id,sales_order_id,order_status FROM production_order WHERE sales_order_id=:order_id ORDER BY order_id;
-- Q9 配置只读
SELECT config_key,config_value FROM sys_config WHERE config_key='sales.order.handover.new-gates';
```

## 5. 测试用例

### A. 权限与菜单（001）

| 编号 | 优先级/类型 | 关联卡 | 前置数据 | 操作步骤 | 预期结果（含 DB 断言） | 证据方式 |
|---|---|---|---|---|---|---|
| TC-PERM-001 | P0 正例 | 001 | U-ENG、U-ADMIN 重登录 | 分别展开“工程管理”“产品管理” | “工程作业规范”只出现在工程管理；产品管理无同名入口；Q1 中 407 的父菜单为工程管理 | 两角色菜单截图、Q1 |
| TC-PERM-002 | P0 正例/负例 | 001 | U-SALES/U-ENG/U-AUDIT/U-NONE | 进入工程作业规范列表，观察“制定规范/继续制定/转交/发布/打印或导出”；再直接调用对应接口 | 按 `engineering:work-spec:view/edit/publish/export` 精确显示；U-NONE 接口 403；Q1 权限码无旧 `engineering:spec:*` | 四角色截图、403 响应、Q1 |
| TC-PERM-003 | P0 负例 | 001 | 仅持有旧 `product:edit` 或旧工程权限的隔离账号 | 直接打开工程作业规范并调用保存/转交接口 | 页面只读或拒绝进入，写接口 403；旧权限不再满足；Q1 不给该角色 405/406/418 新权限 | 截图、响应、Q1 |
| TC-PERM-004 | P1 正例 | 001 | U-SALES 有订单查看、U-ENG 有规范查看、U-AUDIT | 分别从订单/规范入口执行“预览打印当前版本”、规范打印/导出 | 只读入口按当前 OR 权限开放；无权限账号 403；操作不改变规范/订单状态，Q2/Q3 前后相同 | 截图、响应、Q2/Q3 |
| TC-PERM-005 | P1 负例 | 001 | 管理员变更测试角色授权但账号尚未重登录 | 旧会话观察按钮，再退出重登录 | 旧会话不虚假即时获得权限；重登录后菜单与按钮按新快照生效；Q1 与新会话权限一致 | 前后截图、登录响应、Q1 |

### B. 订单交接确认页（003）

| 编号 | 优先级/类型 | 关联卡 | 前置数据 | 操作步骤 | 预期结果（含 DB 断言） | 证据方式 |
|---|---|---|---|---|---|---|
| TC-HANDOVER-001 | P0 负例 | 003 | U-SALES，O-DRAFT-BAD | 销售订单点“提交审核”，打开“订单交接确认”，点“保存并提交审核” | 顶部显示“商务字段需要先补全”及具体缺项；提交失败，Q2 `order_status=1` | 弹窗截图、接口响应、Q2 |
| TC-HANDOVER-002 | P0 正例 | 003 | O-DRAFT-EMPTY 商务完整、无规范/图片 | 打开交接页并提交 | 显示工程资料不阻断提示；可保存并提交；Q2 状态进入 2，未凭空生成图片 | 截图、响应、Q2/Q7 |
| TC-HANDOVER-003 | P1 正例 | 003 | O-MIX | 打开交接页 | P-NONE/P-OLD/P-READY 分别显示“需制定/需变更/已有可用”，版本号与 Q3 一致 | 表格截图、Q3 |
| TC-HANDOVER-004 | P1 正例 | 003 | O-MIX，系统建议含需/不需打样 | 查看“是否打样”，修改“需打样”勾选后点“仅保存” | 展示“系统建议：需打样/不需要”；人工勾选被保存；Q2 明细 `need_sample=1/0` | 截图、保存响应、Q2 |
| TC-HANDOVER-005 | P1 正例 | 003 | 责任矩阵含有负责人及仅组队列两种产品 | 打开交接页 | “承接组 / 人”显示昵称或“组队列”及 groupKey，不显示裸用户 ID；只读数据与责任矩阵一致 | 截图、预览响应 |
| TC-HANDOVER-006 | P0 正例 | 003 | O-MIX | 修改多行 need_sample 和交接说明，点“仅保存”，关闭后重开 | 勾选、说明、失败标记完整回显；Q2 `handover_note/need_sample` 与页面一致 | 前后截图、Q2 |
| TC-HANDOVER-007 | P1 正例 | 002/003 | O-DUP 同产品两行 | 打开交接页查看汇总，完成审核后查任务 | 汇总“工程规范”按产品计 1；Q4 仅一条开放 SPEC_PREP，Q4 demand 挂两条 order_item | 截图、Q4 |
| TC-HANDOVER-008 | P1 负例 | 003 | 人工构造派发失败或打样失败结果 | 重开交接页，分别点“重试派发”“重试生成” | 显示“工程任务派发失败…”或“上次生成样品单失败…”；重试成功清空 Q2 错误，失败保留错误且可再次重试 | 截图、响应、Q2 |

### C. 提交与审核（003）

| 编号 | 优先级/类型 | 关联卡 | 前置数据 | 操作步骤 | 预期结果（含 DB 断言） | 证据方式 |
|---|---|---|---|---|---|---|
| TC-SUBMIT-001 | P0 正例 | 003 | O-DRAFT-EMPTY | “提交审核”→“保存并提交审核” | 零工程资料订单提交成功；Q2 状态 1→2，工程资料为空不成为错误 | 截图、响应、Q2 |
| TC-SUBMIT-002 | P0 正例 | 003 | 状态2订单、零资料 | U-AUDIT 点“开始审核”后“审核通过” | 审核不被工程资料卡住；Q2 状态 2→3→4；派发失败也不回滚状态 | 截图、响应、Q2 |
| TC-SUBMIT-003 | P1 正例 | 003 | O-REJECT | 审核驳回，销售补字段后重新提交 | Q2 4? 不应出现；实际为 3→5→2；交接说明和有效勾选回显，旧失败信息按实现清理 | 流程截图、Q2 |
| TC-SUBMIT-004 | P0 负例 | 003 | 隔离环境开关 false、工程资料缺失 | 读取 Q9 确认 false，再提交/审核 | 旧门禁重新生效并返回旧规则文案；Q2 状态不越迁；切换动作不由本卡提供 | 响应、Q9/Q2 |
| TC-SUBMIT-005 | P1 负例 | 003 | 草稿、待审核、审核中、驳回、取消各一单 | 按页面可见动作及直接接口尝试非法跳转 | 仅允许 1→2→3→4、3→5、5→2 等当前枚举路径；非法跳转 4xx，Q2 不变 | 按钮截图、响应、Q2 |

### D. 工程任务派发（002）

| 编号 | 优先级/类型 | 关联卡 | 前置数据 | 操作步骤 | 预期结果（含 DB 断言） | 证据方式 |
|---|---|---|---|---|---|---|
| TC-WORK-001 | P0 正例 | 002/003 | P-NONE 所在订单审核通过 | 审核通过后打开“工程管理 / 工程任务” | 生成一条 `SPEC_PREP/PENDING`；Q4 product/order 正确，demand 指向订单明细 | 列表/详情截图、Q4 |
| TC-WORK-002 | P0 正例 | 002 | O-DUP | 审核通过后重复刷新/重试派发 | 同产品仅一条开放 SPEC_PREP；两条 demand 均在，重复重试不增加任务/需求 | 响应、Q4 |
| TC-WORK-003 | P0 负例 | 002/016 | P-NONE 明细结论 NEW_DRAWING | 人工发起或重试工程任务 | 无已发布规范不得建 DRAWING，返回“没有已发布的作业规范版本”；改派为 SPEC_PREP；Q4 无开放 DRAWING | 响应、Q3/Q4 |
| TC-WORK-004 | P0 负例 | 002 | 同一 item 并发发送两次派发/发起请求 | 两请求并发完成后查询 | 唯一键挡重复；至多一条开放任务及一条对应 demand；失败请求为可识别业务冲突而非 500 | 两响应、Q4 |
| TC-WORK-005 | P1 负例 | 002 | O-CANCEL 已有开放 DRAWING/SPEC_PREP demand | 取消订单 | 本单 DRAWING `INVALID`；SPEC_PREP 的本单 demand `CLOSED`，有其他需求则任务保留，否则失效；Q2 状态10 | 截图、Q2/Q4 |
| TC-WORK-006 | P0 负例 | 002/003 | 注入派发失败 | U-AUDIT 审核通过，再点“重试派发” | 审核仍为4；Q2 写 `work_item_dispatch_error`；重试成功清空并生成任务，重复重试幂等 | 响应、Q2/Q4 |
| TC-WORK-007 | P1 正例 | 002 | O-A/O-B 同含 P-SHARED 且无规范 | 两单先后审核通过 | 仅一条产品级 SPEC_PREP，Q4 demand 含两订单各自明细；取消一单不关闭另一单需求 | 详情截图、Q4 |

### E. 规范发布与复评（001/002）

| 编号 | 优先级/类型 | 关联卡 | 前置数据 | 操作步骤 | 预期结果（含 DB 断言） | 证据方式 |
|---|---|---|---|---|---|---|
| TC-SPEC-001 | P0 正例 | 001/002 | 开放 SPEC_PREP、WS-DRAFT | U-ENG “去制定规范”，完成后 U-ENG/发布人点“发布” | 新版本 Q3 `PUBLISHED` 并绑定；事务提交后 SPEC_PREP/Demand 自动 DONE/CLOSED | 截图、发布响应、Q3/Q4 |
| TC-SPEC-002 | P1 正例 | 002 | 同任务两条 demand，其中一条指纹仍匹配、一条已变化 | 发布后查看详情“复评”列 | 两条分别复评；匹配项关闭，变化项保留待处理或形成后续任务；Q4 状态逐条一致 | 详情截图、Q4 |
| TC-SPEC-003 | P0 负例 | 014/015/002 | 已有沿用/新出图确认事实 | 修改工程要素并发布新规范 | 原确认事实回未决或失效，不能继续作为齐套依据；旧任务保留历史，新任务/需求按新基准产生 | 确认页截图、Q3/Q4/Q5 |
| TC-SPEC-004 | P1 正例 | 015/002 | 订单已审核，某明细尚无结论 | 在确认书工作台补录“新出图/沿用/无需确认” | 结论追加成功；NEW_DRAWING 在规范可用时生成 DRAWING，其他结论关闭开放 DRAWING；Q5/Q4 一致 | 截图、响应、Q4/Q5 |
| TC-SPEC-005 | P1 负例 | 001/002 | U-SALES/U-NONE/U-ENG | 分别调用发布、复评关联操作 | 仅 publish 权限可发布；任务编辑/管理权限按接口分离；越权 403 且 Q3/Q4 无变化 | 403响应、Q3/Q4 |

### F. 出图（002/016）

| 编号 | 优先级/类型 | 关联卡 | 前置数据 | 操作步骤 | 预期结果（含 DB 断言） | 证据方式 |
|---|---|---|---|---|---|---|
| TC-DRAW-001 | P0 正例 | 002/016 | 已审核、规范已发布、结论 NEW_DRAWING | 保存结论/重试派发 | 生成 `DRAWING/PENDING`，order_item_id、spec_version_id、confirmation_record_id 正确 | 页面截图、Q4/Q5 |
| TC-DRAW-002 | P0 正例 | 002/016 | 开放 DRAWING、IMG-OK | 工程任务点“上传并完成”→“上传确认图”→“确认完成” | 提示“工程任务已完成，订单确认资料已回写齐套”；Q4 DONE，Q5 IMAGE_READY | 截图、响应、Q4/Q5 |
| TC-DRAW-003 | P0 负例 | 014/016 | IMG-WRONG 或篡改 SHA | 用错误 source_id/source_type 附件完成任务，或上传后替换内容 | 返回“无效或不属于当前订单明细”等；Q4 仍 PENDING；Q7 必须 `order_confirmation_item + itemId` 且 SHA 与确认记录一致 | 响应、Q4/Q7 |
| TC-DRAW-004 | P1 负例 | 014/016 | 同产品两条明细，仅第一条有图 | 尝试用第一条 attachmentId 完成第二条任务 | 后端拒绝，第二条不齐套；Q7 source_id 不能共享，Q5 两明细状态不同 | 响应、Q5/Q7 |
| TC-DRAW-005 | P1 负例 | 014/016 | 已沿用历史图后将其失效/删除引用 | 刷新确认工作台并生成确认书 | 明细回未齐套或生成被拒；失效图片不能沿用；Q7 非 active/deleted=1，Q5 不得 READY | 截图、响应、Q5/Q7 |

### G. 打样（003）

| 编号 | 优先级/类型 | 关联卡 | 前置数据 | 操作步骤 | 预期结果（含 DB 断言） | 证据方式 |
|---|---|---|---|---|---|---|
| TC-SAMPLE-001 | P1 正例 | 003 | 草稿明细 | 交接页勾“需打样”，点“仅保存”，重开 | 勾选回显；Q2 `need_sample=1`，未审核前 Q8 无样品单 | 前后截图、Q2/Q8 |
| TC-SAMPLE-002 | P0 正例 | 003 | need_sample=1、订单审核通过 | 审核完成后查看交接页及样品单 | afterCommit 生成关联样品单并进入工程接单链；Q2 `need_sample=2`，Q8 source_order/item 唯一 | 截图、Q2/Q8 |
| TC-SAMPLE-003 | P0 负例 | 003 | 注入样品创建失败 | 审核通过后重开交接页，点“重试生成” | 审核不回滚；显示“生成失败，可重试”，Q2 need_sample=-1 且 sample_create_error 有值；成功重试转2并清错 | 截图、响应、Q2/Q8 |
| TC-SAMPLE-004 | P1 负例 | 003 | 已有关联样品单、need_sample=2 | 重复审核回调/重试生成 | 不重复创建；页面显示“已生成样品单”且复选禁用；Q8 仍一条 | 截图、响应、Q2/Q8 |

### H. 确认书（017）

| 编号 | 优先级/类型 | 关联卡 | 前置数据 | 操作步骤 | 预期结果（含 DB 断言） | 证据方式 |
|---|---|---|---|---|---|---|
| TC-DOC-001 | P0 负例 | 017 | 至少一条 WAITING_DECISION/WAITING_DRAWING | 打开确认书工作台，点/直调“生成确认书版本” | 按钮禁用或接口返回“订单明细尚未齐套”；Q6 版本数不增加 | 截图、响应、Q5/Q6 |
| TC-DOC-002 | P1 正例 | 015/017 | 审核后有未决明细，具备决定权限 | 工作台补录沿用/新出图/无需确认并完成必要特批/图片 | 所有明细 READY 后“生成确认书版本”可用；Q5 每条有可追溯结论 | 截图、响应、Q5 |
| TC-DOC-003 | P0 正例 | 017 | 全部齐套 | 点“生成确认书版本”并确认 | 追加 Vn，不覆盖旧版；冻结订单、明细、规范版本、图ID/SHA、公司抬头；Q6 version_no/sha256 有值 | 确认弹窗/成功提示、Q6 |
| TC-DOC-004 | P1 正例 | 017 | 已有 V1/V2 | 选择各版本，点“预览打印当前版本” | 打印内容随所选冻结版本，不混入当前工作态；页面显示版本、生成时间与 SHA；Q6 对应版本不变 | 两版本打印截图/PDF、Q6 |

### I. 回签与排产（018）

| 编号 | 优先级/类型 | 关联卡 | 前置数据 | 操作步骤 | 预期结果（含 DB 断言） | 证据方式 |
|---|---|---|---|---|---|---|
| TC-RECEIPT-001 | P0 负例 | 018 | O-RECEIPT 有 V1 后又生成 V2 | 选择 V1 上传回签并登记 | 拒绝非最新冻结版本；Q6/Q2 无回签、订单不进6 | 响应、Q2/Q6 |
| TC-RECEIPT-002 | P0 负例 | 018 | V2、RECEIPT-OK/IMG-WRONG | 用错误归属或错误 SHA 附件登记 | 仅 `sales_order_confirmation_document + documentId` 且哈希匹配可用；错误附件被拒；Q7/Q6 无新增回签 | 响应、Q6/Q7 |
| TC-RECEIPT-003 | P1 负例 | 018 | V2 已成功回签 | 重复提交同版本/同附件或并发两次 | 唯一约束挡重复；至多一条有效回签，重复请求不制造两次状态迁移 | 响应、Q6 |
| TC-RECEIPT-004 | P0 正例 | 018 | 状态4、最新版本、合法回签件、U-RECEIPT | “上传客户回签件”后登记 | 提示“客户回签已登记，订单已确认”；Q2 状态4→6；Q6 回签精确指向最新 document_id | 截图、响应、Q2/Q6/Q7 |
| TC-RECEIPT-005 | P0 负例 | 018 | 未回签状态4及伪造生产工单 | 点“生成生产计划”，并直调开工接口 | 页面/接口提示“客户回签确认后才能生成生产计划/开工”；Q8 无新增生产单或状态不前进 | 截图、响应、Q2/Q8 |
| TC-RECEIPT-006 | P1 正例 | 018 | 已有多版及合法回签 | 打开工作台历史，查看/打印旧版和回签 | 历史显示版本、回签附件、操作人、时间、SHA；旧版不可覆盖或删除；Q6 记录只追加 | 历史截图、下载响应、Q6 |

### J. 回归与双轨

| 编号 | 优先级/类型 | 关联卡 | 前置数据 | 操作步骤 | 预期结果（含 DB 断言） | 证据方式 |
|---|---|---|---|---|---|---|
| TC-REG-001 | P0 正例 | 003 | 重启后默认配置 | 读取 Q9，以普通订单走交接提交 | 默认 `true`；使用新交接门禁，工程资料不阻断；Q2 按新流程迁移 | Q9、截图、Q2 |
| TC-REG-002 | P1 正例 | 003 | 代码审查环境，日期不晚于 2026-12-31 | 检查旧门禁分支引用，开关 false 只读验证 | 旧分支保留且可由开关调用，但无新增写入口；文档注明 2026-12-31 后另卡清理 | 源码定位、Q9、响应 |
| TC-REG-003 | P0 负例 | 017/018 | 尝试绕过齐套/最新版本/回签 | 直接调用生成确认书、登记回签、生成计划、开工接口 | 017/018 后端门禁均未因003放宽；每步4xx且 Q2/Q5/Q6/Q8 无越权变化 | 四类响应、Q2/Q5/Q6/Q8 |
| TC-REG-004 | P1 负例 | 001/002/016 | 各角色重登录 | 搜索菜单及权限快照中的旧“出图任务”入口/旧权限，再调用旧接口 | 旧菜单/权限/接口清零或404/403；统一入口仅“工程任务”及 `engineering:work-item:*`；Q1 无旧授权 | 菜单截图、响应、Q1 |

## 5.1 执行口径补充（2026-12-13）

1）015 已暂停客户版本/变化说明：订单表单不显示两列，交接页不显示客户版本、不因“客户版本未申报”阻断。B/C 组涉及客户版本的步骤跳过该字段填写与断言；确认书/审核域仍保留 014 判断，执行到该处按实际页面记录。
2）Owner 选择 A：故障注入与并发用例统一标“自动化覆盖”，手工验收不执行——TC-WORK-004、TC-WORK-006、TC-SAMPLE-003、TC-RECEIPT-003；由 EngineeringWorkItemServiceTest、OrderWorkItemDispatchServiceTest、OrderHandoverSampleServiceTest 等覆盖。
3）测试账号与数据见 dev-20261213-012 文档：qa_sales/qa_audit/qa_eng/qa_mgr/qa_receipt/qa_none/qa_waive，TEST-EMPTY/MIX/DUP/REJECT/CANCEL 五张单。
4）执行前先做版本检查；未重启只记“阻塞：运行版本未加载”。

## 6. 执行顺序与证据归档

1）重启后的隔离验收环境先执行 A/J 权限与开关，再执行 B/C 商务主链，随后 D/E/F/G 工程与打样，最后 H/I 确认书与回签。任何前置失败均停止依赖用例，不通过改库伪造“通过”。

2）每条证据包命名 `TC-编号_时间`，至少包含页面截图、关键接口请求/响应（脱敏）和对应只读 SQL 输出；并发用例保存两份响应及唯一键查询结果。

3）执行记录使用“通过/失败/阻塞/未执行”，本文初始状态全部为“未执行”。运行态服务未重启时，只允许记录“阻塞：运行版本未加载”，不得记录通过。

## 7. 清理步骤

1）优先使用页面提供的“取消订单”“撤回”“重开”等业务动作关闭测试数据；禁止直接删除任务、确认事实、确认书版本、回签、附件引用或操作日志。

2）恢复隔离环境中的配置开关和测试角色授权须由配置/权限管理员按变更记录执行，随后账号退出重登录；本卡只提供 Q1/Q9 复核，不提供改数 SQL。

3）附件按系统正常解绑/保留策略处理；已被冻结确认书或回签引用的附件不得删除。样品单、生产单按各自撤销流程清理。

4）清理后用 Q2—Q9 只读复核：无开放测试工程任务、无意外生产开工；追加型历史仍保留并标识测试订单，不以物理删除伪造干净环境。

## 8. 本卡验证边界

- 本卡只运行文档门禁，不执行上述 53 条业务用例，不调用业务写接口，不启停服务，不写正式库。
- 001—003 如继续返工，执行卡应先对照当前页面文案、接口和迁移更新本用例；不得为满足旧用例擅改实现。
