# 普通移库流程与批次追溯保护交付

任务码：dev-20261119-005。执行者：Codex；独立验收：Owner。授权：用户“明白，你来修复”，并对字段、来源快照与唯一键调整明确回复“允许”。状态为执行者自查待审核，不代替Owner验收。

背景与现状证据

原确认出库按材料和整个仓库FIFO扣减，未限定所选库位和库存行；原入库按材料与批号LIMIT 1找来源，不能保证批次来源、成本和计量依据。原Mapper将文本approved/out_confirm/in_confirm与数字状态混用。前端仅选材料和仓库，且审批/收发调用未传Controller原先必需的操作者参数。004已经提供分层、末级、容量和细分凭证保护，但没有完成普通移库流程。

方案与交付行为

1）复用调拨列表、建单、审批、确认调出/调入；允许同仓已有库位、临时堆放与正式位双向，以及跨仓原审批收发流程。前端按源仓库→源启用末级→具体库存行选批，另选目标仓库及已有启用末级，不创建子库位。
2）选批元数据以服务端库存行和inventory_item为准，不采信客户端材料、成本、批号和来源字段。支持成品material_id为空；数量正数且最多4位小数，同一源行不重复添加，源目标不能相同。未知成本不伪造0，不混加不同记账单位的数量。
3）确认出库只锁定所选source_stock_item_id，核对inventory_item_id、源仓库、源库位、批号、生效状态及可用量；不能借其它库位/批次补量，不能移走预留，物理卷只能整卷，既有制造分配保护继续经统一变动入口执行。
4）出库时冻结实际库存来源事实：原库存行、统一物品、批号、原入库明细、IQC/lot、生产/失效日期、成本、卷号和参数、计量快照。收货按冻结事实承接，不再从材料+批号猜测；出库后原来源元数据变化不会替换快照。
5）目标按实际物品、位置、批号查询候选，并比较原入库来源、IQC/lot、成本、日期、卷参数及计量快照。完全兼容才复用原行；不同来源独立存放。未知来源只复用同原行/同根移库来源，不能把“都为空”当成来源相同。lineage_key只分隔根库存来源，不是余额真源。
6）沿用InventoryStockMutationService.applyDelta与既有transfer_out/transfer_in枚举；交易携带实际stock_item_id、调拨明细source_item_id及lot。仓库按ID排序锁定，单据行锁与数字预期状态更新保护重复确认；READ_COMMITTED避免等待仓库锁前建立的旧快照覆盖最新库位规则。每次确认的库存、流水、出入数量、来源快照、单据状态和同步审计同事务，失败回滚。
7）取消已调出单按实际out_quantity和冻结来源回补；已完成/已关闭/已取消单不能再次取消或回补，通用update-status不允许绕过收发重开凭证。004的LS细分凭证仍不能经普通生命周期重复过账。
8）审批与收发操作者从登录态读取，忽略客户端伪造姓名/ID；审批和确认收发沿用页面已有inventory:transfer:approve权限。选位与选批读入口使用inventory:transfer:add，不要求新增权限或借用库位维护权限。接口返回false时页面显示未执行提示，不误报成功。
9）前端选项只显示启用末级，切仓库/源库位清旧选择；请求序号拦截迟到、关闭/卸载后回填。统一复用TransferOrderStatusEnum数字具名成员，删除页面状态映射；状态基线只删除本页已清的6条，不新增例外。未知金额显示破折号，避免空值渲染崩溃。

数据与迁移

1）442_transfer_source_snapshot.sql：inventory_transfer_item新增source_stock_item_id、outbound_snapshot及源行索引；inventory_stock_item新增lineage_key，唯一键保留物品/仓库/位置/批次/卷维度并增加根来源分隔。历史库存行分隔键为空串，历史单据不猜测回填，无新增表，无业务数量/流水订正。
2）通过scripts/db-migrate.sh预览后执行并记账、同名归档。准备编号时账本439，发现并发任务已占440/441，改本任务未应用草稿为442；后续443先完成，不影响442独立记账。账本ops.schema.file.442与归档SHA256均为194a19d06d3c7b3517b39ffdd0fe48ecc611e901c12059ed9da282cc2401f9c3。
3）使用已有手工备份jjx_erp_db_backup_20261204-1125.sql（7364804字节、152表），入口校验不含hr_employee；SHA256为2a94fba727f045aa8a48f17d552b1949f07379f7a3b385dc99b7ae0b2815a05d。没有生成、删除或提交备份及其它会话备份日志。
4）迁移前后库存行数、库存/预留合计、流水数、调拨主明细数一致；新列和索引通过信息模式及迁移指纹回查。旧未出库单缺源引用时提示取消后重选建单；旧已出库单缺来源快照时拒绝猜测收货/回补，需依据原流水单独核对；不改原凭证。
5）新查询无跨聚合JOIN；复用既有库位QueryMapper读模型（按位置过滤、库存与物品主键关联），新增过账查询为单表按主键/位置索引读取。来源lot读取沿用已有单表追溯查询。

验证步骤与真实结果

1）后端定向30项全部通过：InventoryTransferMysqlTest 11项（真实MySQL会话临时表，真实批次/汇总/流水/调拨/审计mapper）、LocationHierarchyMysqlTest 12项前置回归、InventoryTransferInvariantTest 4项状态边界、LocationSubdivisionTransferGuardTest 1项覆盖所有LS生命周期入口、InventoryTransferConcurrencyTest 2项H2多连接并发。覆盖A10/B5移3成A7/B8、其它批次不变、同批异来源分隔、来源变更后仍用出库快照、成品/未知成本、整卷/预留、容量失败、审计故障全回滚、取消回补、旧单拦截、禁用/非末级/仓库归属及重复状态。
2）并发集真实执行服务与Mapper事务锁：重复确认调出和调入各只过账一次；两张单竞争同一源行时不足一方失败、不借量、不超扣。此证据来自H2内存数据库多连接，不宣称正式MySQL多连接运行态已验证。MySQL临时表集前后正式业务库指纹不变。
3）旧004测试汇总替身仍按物品单汇总，与后续386按物品+库位的真实结构不符；本次将两个MySQL定向集都改为真实InventoryStockMapper，汇总断言按位置合计，前置12项全部通过。
4）最小后端命令：JJX_TEST_MYSQL=1 MAVEN_OPTS=-Xmx1536m timeout 120 mvn -o -f .tmp/transfer005/pom.xml -Dtest=InventoryTransferMysqlTest,InventoryTransferConcurrencyTest,LocationHierarchyMysqlTest,LocationSubdivisionTransferGuardTest,InventoryTransferInvariantTest -DargLine=-Xmx768m test，退出0；正式使用jjx-server/pom.xml可指定同样测试集。隔离POM仅重定位生产源/测试源/构建目录并限定测试编译范围，避免其它在制菲林测试的类型错误，不修改依赖或业务源码。生产全量编译也由此执行。
5）前端真实Element Plus组件10项（普通移库5+库位前置5）通过：精确源行/两个库位提交、成品不依赖materialId、末级及停用祖先、预留耗尽过滤、切换清旧选择、迟到/关闭请求、失败清空、缺批不提交、数字状态与终态动作。命令systemd-run --user --scope -p MemoryMax=1G -p MemorySwapMax=0 -- bash -c 'cd jjx-web && timeout 120 npx vitest run src/views/inventory/transfer/__tests__/transfer.spec.ts src/views/inventory/warehouse/__tests__/locationHierarchy.spec.ts --maxWorkers=1'，退出0。
6）vue-tsc及vite生产构建通过，Node3GiB、timeout300秒；未启动开发服务器或重启任何服务。status-enums/docs/migration-collation/diff通过，状态基线减少6条。
7）正式库stock strict五项全0；表基线通过（旧spec两表已被其它任务处理，本卡未变更表基线）。collation strict、notnull、lot strict、IQC lineage strict、quality ledger strict、doc-no分别通过。
8）npm run validate退出1，停在已有网版ScreenWorkflowNotifications.java:29的action.equals("fail")大小写误报（本卡不涉及网版）；未改该文件或扩大豁免，后续全部门禁单独执行并保留结果。首次全测试编译被其它在制菲林测试类型错误阻挡，改用定向测试编译；首次新测试夹具的非标准计量JSON和格式比较断言已修正，不将失败日志计作成功。

待确认点与遗留

字段和唯一键调整已由Owner明确允许，无待定业务规则。代码与迁移完成后提交推送，任务回写待审核及完成时间；提交哈希记录sys_task，报告不自引用哈希。需用户重启后端、发布前端后验证浏览器与独立验收，正式库多连接运行态未验。旧缺来源单据保持保护，不做历史数据订正；无关网版大小写门禁及全库其它业务写路径不在本卡扩改范围。
