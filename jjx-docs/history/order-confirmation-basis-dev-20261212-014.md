# 销售订单确认子流程领域模型与确认基准

任务：dev-20261212-014；2026-12-12。用户授权实施本卡，后续015—018分别负责审核集成、工程出图任务、确认书工作台、客户回签及生产门禁。

## 已实现范围

`sales_order_confirmation` 是订单确认聚合的追加事实版本，一条记录对应一个 orderItemId 的一次结论或流转。订单主状态不变，历史记录不覆盖。主订单行锁→精确明细锁串行化同单确认动作；expectedRecordId 为上次记录ID，首次传0，重复/过期提交返回冲突。操作者、操作时间、审批人及审批依据进入版本快照。

结论：REUSE_HISTORY 沿用历史、NEW_DRAWING 新出图、NO_CONFIRMATION 无需确认。子流程状态：UNDECIDED、WAITING_DRAWING、WAITING_APPROVAL、READY、CUSTOMER_CONFIRMED，由当前各明细事实推导，不存第二份汇总状态。

## 工程指纹 schema=1

明细规格、客户物料号、产品ID，以及订单明细明确绑定的已发布作业规范版本的工程内容：产品specJson、凹凸、工程要求、刀模引用、适用性、BOM、路线、印刷快照及规范工程文件ID/内容哈希。对象键排序，数组保留顺序，路线工序顺序变更不能被排序掩盖。客户版本另行精确比较。缺客户版本、有效发布规范或完整DOCSET_JSON时给MANUAL_REVIEW，禁止生成正式结论。

排除订单数量、单价、金额、币种、交期；工程树内的成本金额及编制/修改人、时间字段也排除。发布规范版本ID作为追溯来源保存，历史匹配比较内容指纹而不强制版本ID相同；本单已决结论若重新绑定规范版本则须重新确认。变化说明非空视为显式申报变化，不允许自动沿用。schema字段属于指纹，未来修改字段口径必须升schema。

首次无历史→FIRST_CONFIRMATION；相同客户/产品、工程指纹、客户版本且有效客户确认图→REUSABLE；不一致或历史图失效→ENGINEERING_CHANGED。自动建议考察最近100条客户确认事实，历史页面独立分页；人工指定更早历史时，后端仍按客户/产品/指纹/客户版本/客户确认事件/图片有效性逐项复核，不受建议窗口限制。

## 确认图及历史基准

作业规范中的标准确认图是模板，不自动成为本订单图。订单确认图来源必须 `biz_type=order_confirmation_item`、`biz_id=orderItemId`，BOUND、未删除、image类型且具SHA256；冻结附件ID、SHA256、文件版本、原订单明细身份。与其它明细同产品也不能冒用。附件删除/解绑通过现有AttachmentAccessService受硬引用保护，使用生成列索引精确查附件ID。

历史基准只来自CUSTOMER_CONFIRMED事件，不能用订单已审核、工程已上传、图片已齐套推断客户确认。历史图删除、归属变化、字节哈希/文件版本变化后失效。沿用历史保留原图片身份、原明细和historyId。无需确认只在独立特批通过后齐套，且不会凭空生成历史图片基准。

## API及后续接入契约

根路径 `/sales/orders/{orderId}/confirmation`：GET汇总；GET `/items/{itemId}/history?pageNum=1&pageSize=20` 分页历史及imageValid；POST `/items/{itemId}/assessment` 申报customerVersion/changeDescription；POST `/items/{itemId}/decisions` 正式结论（conclusion/customerVersion/changeDescription/historyId/reason/expectedRecordId）；POST `/items/{itemId}/waiver-approval` 免确认审批（expectedRecordId/reason）。查询沿用sales:order:view，结论sales:order:approve，免确认审批独立sales:order:confirmation:waive，服务端重复校验，不给现有角色静默授权。权限菜单授权由015接入时登记。

内部事务能力：016在完成工程任务的事务中调用 `confirmOrderImage`；017生成确认书前调用 `requireReady`；018在完成真实客户回签事务中调用 `customerConfirmed` 并传确认依据。这三项要求外层事务（MANDATORY），不开放直接HTTP完成捷径。016需注册order_confirmation_item附件来源、权限与上传归属；018需校验客户回签和确认书版本，再调用基础服务。本卡没有提前把旧生成生产计划入口改为客户确认，也没有提前添加订单主流程门禁。

## 数据库及查询

迁移492新增一张业务事实表，无历史回填。符合建表准入：独立生命周期、后续任务/确认书业务引用、明细1:N事实版本与历史查询、需要审计；无法用订单主状态、配置或现有附件表代替。已登记approvedNewTables与清理归属，随销售业务清理。

写SQL只在OrderConfirmationRepository，读SQL只在OrderConfirmationQuery；均单表，无新增JOIN。订单/明细主键，历史索引idx_confirmation_history(customer_id,product_id,stage,id)，当前明细索引idx_confirmation_item(order_id,order_item_id,id)，冻结附件生成列索引idx_confirmation_image(image_attachment_id)。迁移通过db-migrate唯一入口并使用现有用户手工备份，未自动备份、未启停服务。部署须先迁移再加载新代码。

## 验证与交付

定向测试使用独立H2事务库及MySQL单连接TEMPORARY同名表遮蔽正式业务表；覆盖首次、无变化、工程关键字段、商务字段不触发、客户隔离、标准图不可冒用、历史图删除/哈希/版本失效、同产品重复明细、免确认原因/权限、旧记录冲突、图片齐套不等于客户确认、分页与操作时间保留；H2双线程补充行锁串行化，不能代替正式库并发实测。

运行命令带 `/tmp/jjx-build.lock`、Java21、MAVEN_OPTS=-Xmx768m、测试堆512m、timeout180。MySQL模式 `JJX_ORDER_CONFIRMATION_MYSQL=1 mvn -o -Dtest=OrderConfirmationServiceTest test`；附件保护关联回归 `AttachmentAccessServiceTest`。不运行全量测试，不改前端，不跑vue-tsc。最终结果见任务remark；浏览器和服务运行态未验。

迁移492已应用且归档，账本最大492，正式新表行数0。复用手工备份 `jjx_erp_db_backup_20261212-1031.sql`（160表，SHA256 c601a1c8b1cbee100b88c129017f8bb9f28a7179eee972d38a763671d16dfaa7，已校验不含hr_employee），未新增备份。EXPLAIN三条查询type=ref，分别命中idx_confirmation_item / idx_confirmation_history / idx_confirmation_image，估算rows=1（新表为空，不能据此推断大数据性能）。全库162张基础表字符集漂移0，文档/表基线/差异检查通过。
