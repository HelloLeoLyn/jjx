# 油墨需求单实施与定向验证

任务：dev-20261213-008；执行者：Codex；2026-12-13。原卡迁移504已被`504_order_work_item_dispatch_error.sql`占用并在库中记账；Owner明确采纳顺延505，允许补入库/工单取消通知入口及其定向测试。本记录为执行者自查，交付状态为待审核，不能替代独立验收。

## 行为与范围

需求来源为生产工单、工程打样、手工，性质为CONSUME/REPLENISH。工单色号复用`InkKitService.checkOrder`已有冻结规范解析，只取checks中的有效色号，不使用其中可用罐数作为克数；创建时必须完整匹配冻结色号集合，并通过005档案校验。需求克数人工填写，保留工单冻结规范版本ID和真实来源单号。

可用克数唯一取007的`InkLedgerQuery.summary/batches`；008没有SUM ink_ledger余额，也不读取remaining_grams当可用量。全局消耗缺口按未领用需求−账本可用量计算，排除REPLENISH和CLOSED；单行可用扣除其他需求预占，罐下钻列出预占单号/数量/操作人。同罐预占先锁罐，需求行及罐总量分别校验，预占不写账本。单据关闭保留历史并释放ACTIVE预占。

领用沿用007已有入口（工单齐套“记用墨”）；本页“关联领用流水”选择已过账OUT及本次分配克数，不重复出库。一个OUT可按克数分配多条需求，一条需求可关联多次OUT；总分配不得超过真实OUT量。工单需求只能关联该工单的领用流水；部分领用显示PARTIAL，全部显示FULFILLED。被红冲的流水不计有效满足量，也不能新增关联；展示和后续命令均使用同一服务端进度读模型。

REPLENISH不允许预占、不允许关联OUT、不出现在缺口统计，没有fulfilledGrams/已满足列。通过“关联入库罐”明确归属真实IN，完成量足额后直接COMPLETED；绝不因同色号罐入库自动完成未关联需求。已存在IN在关联时即时确认，待入库关联由同步通知完成。新增分配表表达需求行↔罐/实际流水多对多，不建立需求和调配1:1关系。

007仅在writeInbound完成入账和重算后发布类型化通知，原入账算法不变。生产工单独立取消、销售订单联动取消、通用状态取消三个入口发布取消通知。使用同步ApplicationEventPublisher，异常传播给原事务，需求更新和原入库/取消共同提交或回滚；不经过会吞异常的通知中心。新增setter注入不改变既有构造器，便于旧测试夹具沿用；Spring要求注入publisher。

未修改009合并调配。009或其他上游可在调配创建后显式调用008分配接口（同事务），008识别已存在IN立即更新备货；008不接管调配创建。没有编写合并调配、也没有通过需求关联再次写IN/OUT。

## 迁移与清理

505仅写文件，503/505均未执行。新增ink_demand/line/reservation/allocation，含请求幂等键、来源/状态/色号/罐/流水索引、重量CHECK和FK。按path查现有ink父菜单新增demand子菜单，perms=ink:view，写接口沿用ink:edit；新表同步登记model-baseline和清理SQL，allocation先于ink_ledger、子表先于行/头/批次。无第二套油墨余额表。

部署前Owner需明确授权、手工备份，先执行503再505；当前数据库版本504不代表503已执行，必须按账本逐文件核对。迁移整体执行、FK及菜单幂等未在目标库验证；本卡不执行清库，不启停服务，不push。

## 定向验证

构建串行`flock /tmp/jjx-build.lock`，Java21、MAVEN_OPTS=-Xmx768m、测试堆512m，无clean。运行前load约0.74、可用内存约4GiB。

Maven隔离临时POM沿用正式依赖/处理器，只编译9个改动生产类；其他依赖由当前target/classes打包作为只读class路径。testIncludes限定6个测试/夹具，执行以下4个测试类，不编译其他在制测试或全量测试。正式pom未修改。

```text
JJX_INK_MYSQL_TEST=1 mvn -o -f <临时定向pom> test -Dtest=InkDemandMysqlTest,ProductionOrderInkDemandNotificationTest,InkLedgerMysqlTest,InkLedgerServiceTest -DargLine=-Xmx512m
=> 34 tests / 0 failures / 0 errors / 0 skipped
```

需求MySQL测试14项：冻结色号/非档案/取消工单拒绝；故意将remaining_grams改成999仍只取账本3g；备货100g不进入消耗缺口；同罐跨单预占可见、超预占拒绝且不动账；多次部分领用、多需求共享一次领用和同一入库；超分配拒绝；显式备货入库完成、同色号未关联不完成；关闭与工单取消释放；入库/取消联动失败整事务回滚；请求幂等和内容冲突；红冲后重新反映未满足。临时表只在当前真实MySQL连接创建，借用503夹具；505仅抽取CREATE块改成TEMPORARY并去掉临时表不支持的FK，不执行整份迁移/正式表DDL。其余20项覆盖007账本回归和三个取消入口通知。

预占读模型EXPLAIN（临时表）：r=index/idx_ink_reservation_line/rows1，l=eq_ref/PRIMARY/rows1，h=eq_ref/PRIMARY/rows1；三表JOIN均聚合内FK索引。其他跨资源读取单表批量IN组装，需求的分配量汇总不是油墨余额。正式库计划待迁移后复核。

```text
cd jjx-web
npx vitest run src/views/ink/demand/__tests__/inkDemand.spec.ts src/views/production/printing-kit/__tests__/inkPrecheck.spec.ts --maxWorkers=1
=> 2 files / 9 passed
```

覆盖工单入口只传ID、冻结色号只读、更换工单拒绝旧数据、异步旧请求不覆盖新工单、幂等重试、服务端缺口/预占展示、只关联OUT不重复扣、备货没有已领用/缺口/预占列及关闭原因。定向vue-tsc覆盖需求页/API与printing-kit，router/permission边界使用声明、保留真实request/Axios及其他依赖类型，通过。未跑全项目类型检查。

状态枚举门禁新增0（存量99）；模型基线、迁移collation静态检查通过。共享组件检索后复用EnumSelect、ColorCodePicker、AppDialog；罐/预占和真实流水选择是带资源分析的业务表格，未另造通用选择器。临时构建文件同日清理。

## 待运行态复核

Owner执行503/505后核查FK/菜单权限/整份迁移幂等，再走实际页面、多人并发及真实生产取消/入库联动；本次不宣称已部署或运行态验收。领用实际记账仍从现有齐套入口办理，008负责与需求的分配归属。
