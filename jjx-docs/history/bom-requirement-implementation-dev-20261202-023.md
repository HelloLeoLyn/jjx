# 多层需求计划实施与确认存储提案

任务：dev-20261202-023。执行者：Codex。2026-12-03。
状态：代码与迁移草案已收尾（2026-12-03 lead 接手补齐指纹修复与复验）；用户审批14已允许三表方案及库存预留衔接。正式DDL未授权、未执行，真实业务链路与浏览器未验，整卡仍进行中。

## 已定效果

| 对象 | 本层需求 | 库存实有 | 他需占用 | 可用现货 | 合格在途/在制 | 新增处理 |
|---|---:|---:|---:|---:|---:|---|
| 成品A（件） | 100 | 20 | 0 | 20 | 0 | 生产80 |
| 半成品B（件，A每件用2） | 160 | 70 | 20 | 50 | 20 | 生产90 |
| 原料C（张，B每件用3） | 270 | 300 | 50 | 250 | 40 | 采购0 |
| 辅料D（克，B每件用2） | 180 | 100 | 20 | 80 | 20 | 采购80 |
| 包材（个，A每件用1） | 80 | 70 | 10 | 60 | 10 | 采购10 |

业务计算由后端唯一实现，前端只展示。成品100为需求，80为新增工单数量，开单不得把80再减20。
已有成品按可交付口径处理，不重新消耗其已用包装；半成品按缺口展开原料。
在途只认批准、未收/未入库、交期及单位匹配的供应；指定仓库而来源目的仓不可核实时只展示、不抵扣。
安全库存沿用现有保护策略，全仓扣一次，单仓未有分摊依据不重复扣。异单位数量禁止相加。

## 已核实的缺口与沿用能力

1）现有物料试算已经先汇齐再抵扣、只展开自制缺口；顶层之前未抵扣成品，现补统一PRODUCT身份读取。
2）现有 order_material_reserve 与 sales_order_stock_reserve 均要求真实销售 order_id；独立需求不能伪造销售订单。
3）现货预留数由库存批次与汇总反映，现有 MaterialStockAllocationService 负责销售归属的分配/消费；新需求应接入同一库存预留入口及出库校核，不能只有一份无人遵守的独立占用JSON。
4）采购沿用 PurchasePlanEntryService 的数量/方案校核与 PurchaseOrderServiceImpl 的订单创建审批；不调用已废弃 create-plan-from-suggestions/create-plan-from-alerts。
5）工单沿用 ProductionOrderCreateDTO 与既有生产开单、MATERIAL产出和入库路径。BOM/路线、审批状态机不另建。
6）2026-12-03目标库有 inventory_item 的 PRODUCT 身份；现有无通用制造需求/供给分配表。账本最新432，迁移号实施前重新计算。

## 存储方案（审批14已批准代码与迁移草案）

建议三张表，各有独立职责；不增加库存余额表、不复制采购/工单状态。

| 表 | 主要字段与约束 | 职责 |
|---|---|---|
| manufacturing_requirement | id、request_no唯一、idempotency_key唯一、request_hash、preview_hash、product_id、bom_id、demand_qty、demand_date、warehouse_id、status、input_snapshot JSON、result_snapshot JSON、create/update/cancel人时原因 | 请求幂等、冻结条件及结果、回读和取消审计 |
| manufacturing_requirement_allocation | id、requirement_id、node_key、inventory_item_id、supply_type、source_id、warehouse_id、unit、covered_qty、occupied_qty、consumed_qty、released_qty、parent_allocation_id、status、create/update人时原因；索引(supply_type,source_id,status)、(requirement_id,node_key)、(inventory_item_id,status) | 按数量占用现货/采购行/生产单，部分消费、释放和到货转现货的追溯 |
| manufacturing_requirement_execution | id、requirement_id、node_key、document_type、document_id、document_no、quantity、unit、action_key唯一、request_hash、create人时；唯一(requirement_id,node_key,document_type) | 用户确认的开单动作及双向追溯，独立于旧供应占用，重放不重复开单 |

所有ID BIGINT，数量DECIMAL(24,8)，权威计算快照保留分子/分母；持久数量必须与现有库存/采购精度明确校核，不静默截断。
状态用共享领域枚举：请求CONFIRMED/CANCELLED/INVALIDATED；分配ACTIVE/CONSUMED/RELEASED/TRANSFERRED。无按来源整行独占唯一约束，同来源可分给多个需求但合计不得超可供量。
不复用两张销售预留表：会需要虚假销售单或改变其所有消费者语义。不把执行单据混入供应分配：新开订单尚未批准时不是可抵扣供应。第三张关系表用来防重复开单和双向检索，避免不断改写结果JSON。

## 事务与接口方案（存储批准后实施）

1）preview继续只读，返回服务端规范化条件与供给/BOM指纹；confirm提交幂等键及该指纹。相同键同体回读原结果，同键异体拒绝。
2）确认重新读取资格、单位、仓库、数量和BOM；按统一库存身份ID、来源类型、来源ID升序锁定供给，批次锁内用现有条件预留更新与汇总刷新。冻结结果与分配必须在同一事务提交，任一步失败全部回滚；旧指纹失效拒绝并要求重新试算。
3）锁顺序必须在库存消费、收货转移及取消入口实际统一后再开放confirm；仅在新接口串行不足以证明其他库存入口不会抢走占用。现货数量仍由 applyDelta 与流水负责，确认只改reserved，不写出入库流水。
4）confirm全需求原子确认：现货/在途/在制分配加未覆盖缺口均冻结。缺口保留为待执行，不能把缺口伪装成供应；不做部分确认或自动开单。
5）受控取消释放尚未消费的现货预留/候选供应；已执行单据按原流程撤销/退料，不能删流水或假装未发生。已消费事实与原因保留。
6）采购/生产来源取消、失效、收货/入库须同步检查关联：失效标记、释放与重算要用户可见；到货/入库将同一需求的候选供应分配转成对应真实批次预留，原分配TRANSFERRED并链接子分配，不能候选与现货重复占用。无cron，不偷偷自动重算并改已确认数量。
7）接口候选：POST /production/requirement/confirm；GET /production/requirement/{id}；POST /{id}/cancel；POST /{id}/production-orders；POST /{id}/purchase-orders。开单必须用户明确提交，复用现有权限点及原单据校验/审批。
8）成品工单按冻结80下达，半成品按冻结90下达；原料采购按80g/10盒等缺口，供应商、单位、交期等必填沿用原入口，不擅自取默认值。创建单据与execution关联在同一事务中幂等完成。

## 精确实施白名单与依赖

本阶段：
- jjx-server/src/main/java/com/jjx/production/mapper/ManufacturingSupplySnapshotMapper.java
- jjx-server/src/main/java/com/jjx/production/service/ManufacturingSupplySnapshotProvider.java
- jjx-server/src/main/java/com/jjx/production/service/impl/ManufacturingSupplySnapshotProviderImpl.java
- jjx-server/src/main/java/com/jjx/production/service/impl/ManufacturingRequirementServiceImpl.java
- jjx-server/src/main/java/com/jjx/production/domain/vo/RequirementSummaryVO.java
- jjx-server/src/main/java/com/jjx/production/domain/vo/ProductRequirementVO.java（新增）
- jjx-server/src/test/java/com/jjx/production/service/impl/AbstractManufacturingRequirementTest.java
- jjx-server/src/test/java/com/jjx/production/service/impl/ManufacturingRequirementProductNettingTest.java（新增）
- jjx-web/src/types/production/requirementPlan.ts
- jjx-web/src/views/production/requirement-plan/planModel.ts
- jjx-web/src/views/production/requirement-plan/index.vue
- jjx-web/src/views/production/requirement-plan/__tests__/requirementPlan.spec.ts
- jjx-web/src/views/production/requirement-plan/__tests__/requirementPlanPage.spec.ts（新增）
- 本报告与 jjx-docs/history/INDEX.md

确认阶段新增精确路径已逐次补入sys_task.description。库存衔接候选为 MaterialStockAllocationService、ProductionPickAllocationService、InventoryRollServiceImpl、InventoryOutboundServiceImpl、InventoryInboundServiceImpl，采购 PurchaseOrderServiceImpl、生产 ProductionOrderServiceImpl；必须先核对各入口在制和锁序，精确路径回写后才能进入修改。任何同文件他人在制停止该部分。

## 验证边界与未完成项

本阶段不执行DDL、不改真实业务数据、不启停服务。新表方案已批准；迁移433正式执行仍待用户手工备份及明确授权。
定向单测/隔离H2只证明试算语义，不证明MySQL并发、真实收发存和浏览器。
确认持久化、数量分配、并发、释放、到货转预留、单据关联及真实多层闭环仍为整卡未完成项；本阶段完成不置status2。


## 本轮交付与运行边界

1）后端唯一计算成品现货抵扣及逐层净需求，区分自制与采购缺口；页面按单位汇总，并展示供给批次/仓库/库位及需求路径。
2）新增请求幂等确认/回读、全单事务分配、取消释放与显式有效性核查；旧试算失效拒绝、同键异体拒绝。同来源可按量分给多单，卷材整卷占用。库存写入口applyDelta保护已分配供给，自有工单出库消费同批预留，采购/生产入库转实际批次预留。
3）用户显式生成采购/生产草稿，原单据服务审批不变，开单与追溯关系同事务幂等。成品80直接下单80，冻结结果不做二次库存抵扣；MATERIAL节点沿用明确产出身份。来源取消/驳回/关闭受控失效释放，已消费事实保留。
4）三张新表使用迁移433草案；仅approvedNewTables登记批准例外，不虚增尚未建成的tables基线。幂等键存SHA256避免默认大小写不敏感collation合并不同键；数量分配显式保存PRODUCT/MATERIAL及原始档案ID，入库转移校核同一身份与单位。
5）精确数量不能表示为库存0.0001粒度时确认/开单拒绝，保持试算权威精确分数；不静默截断。指定仓库的已有采购/生产候选因无目的仓仍不抵扣；新建执行单据的分配继承需求仓约束，实际入库仓不符会回滚。
6）已关联确认需求的采购单修改入口会重建明细，因此暂受控拦截，需先取消/释放需求再改；生产数量/单位/交期/归属变化同样受控。金额、复杂包装及计量仍由采购原服务校核，当前需求开单弹窗按基本单位提交，复杂采购参数的页面支持未验。
7）确认接口仅在三表齐全时开放；当前正式库尚未安装433，页面仍只读，已确认列表/开单运行态待迁移后验。未重启后端或任何服务，未向正式业务库写测试库存/订单/流水。
8）验证分别记录：定向Maven覆盖Mapper/Service及隔离H2/MySQL事务；原采购/生产开单服务在新执行测试中使用替身，不代表原审批、FQC、实领/入库整链已跑通。前端为组件替身测试，浏览器实点未验。真实多层make、逐卷收发退、成品批次追溯及独立验收仍需后续完成，整卡不置待审核。


## 2026-12-03 接手与指纹修复（lead）

Codex 于 19:38:48 触达用量上限（task_complete usage_limit_exceeded）停止，工作区保留全部未提交改动、没有提交。lead 接手后复跑定向测试，16 项确认/执行测试报“需求或供给已变化”。

定位：`previewToken` 在补展示名之前计算，但同一事务内 MyBatis 一级缓存会复用供给对象；第二次试算时对象已带 warehouseName/locationName，同一份试算前后指纹不同。修复：指纹计算剔除 warehouseName/locationName 两个纯展示字段，数量/身份/单位/仓库ID仍在指纹内，库存或供给数量变化仍会拒绝旧指纹。

复跑：定向 Maven 71 项（含隔离 MySQL 10 项）全过；前端 15 项与 vue-tsc 通过；status-enums / model-baseline / docs / collation / migration-collation / notnull / stock strict（五项全 0）/ lot / iqc-lineage / quality-ledger / doc-no 通过。`check:result-case` 在 HEAD 已有 4 处违规（印刷网版 ScreenService 等，属 dev-20261202-011 等已提交文件），不在本卡白名单，未修改。

2026-12-03 迁移执行：Owner 手工全库备份 jjx-docs/sql/backups/jjx_erp_db_backup_20261203-1957.sql（151 张表，已排除 hr_employee）并授权后，经 db-migrate.sh 执行 433：三表建成、账本 433、文件归档 applied/；00_clean_test_data.sql 补三条 TRUNCATE 与三项应为 0，模型基线闸恢复通过。仍未完成：页面与真实多层制造链路未验；整卡保持进行中。
