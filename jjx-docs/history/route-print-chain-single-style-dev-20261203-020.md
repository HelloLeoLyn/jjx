# 工艺路线印刷工序改菲林样式链式单选与缺版提醒（dev-20261203-020）

2026-12-03。用户口径：印刷按菲林样式印，**一道工序对应一个样式**；「网版/菲林/样式」用搜索器整条链单选、不再勾选；草稿样式与未晒版可先保存，提交审核阶段再拦；查询接口用样式做主表。

## 口径

1）一行印刷工序 = 一条链：`网版（可空）/ 菲林档案 / 样式（唯一）`；样式未挂档案时不进候选，提示先在菲林档案中关联。
2）保存允许草稿样式、未晒版、无建议版；提交/批准才要求：已绑样式、恰好 1 个样式、同路线样式不重复、样式已启用（DRAFT/DISABLED 拦）。
3）建议网版只做结构校验（来源覆盖该样式）；版当前是否可用由齐套/开工复核，避免洗版、换框把草稿路线或审批卡死。
4）缺版提醒：提交审核、审批通过、发布生产规范三处按冻结绑定重算，有缺口发 `printing.route.missingplate` 站内信+待办（同一路线版本+缺口集合去重）；网版放行后按样式反查受影响路线，满足则自动关闭待办。
5）样式目数默认带出为找版上下限（仅两者都为空时），色号仍可本行覆盖；位置沿用结构页签。

## 实现

1）前端：新增 [PrintChainSelector.vue](../../jjx-web/src/views/product/route/components/PrintChainSelector.vue)，远程搜索整条链、单选、无勾选框；[RouteItemIconEditor.vue](../../jjx-web/src/views/product/route/components/RouteItemIconEditor.vue) 列名改「网版 / 菲林 / 样式」，[RouteFormDialog.vue](../../jjx-web/src/views/product/route/components/RouteFormDialog.vue) 传产品；`filmModelApi.styleChains` 调新接口。
2）后端读模型：[PrintChainQuery.java](../../jjx-server/src/main/java/com/jjx/engineering/printing/film/PrintChainQuery.java)（样式主表 + 档案两表 JOIN + 网版 JSON_TABLE 批量 IN，单查询 ≤3 表）、[PrintChainService.java](../../jjx-server/src/main/java/com/jjx/engineering/printing/film/PrintChainService.java)、控制器 `/engineering/printing/style-chains`。
3）路线校验：`EngineeringRoutingServiceImpl` 保存时单样式 + 同路线样式唯一 + 建议版覆盖校验；提交/批准时补启用状态、重拍快照（提交时写回）、只做结构校验；发布规范未绑样式改为明确文案（[WorkSpecDocsetSnapshotService.java](../../jjx-server/src/main/java/com/jjx/product/service/WorkSpecDocsetSnapshotService.java)）。`FilmPlateService.requireCovers` 为结构校验入口。
4）提醒：[RoutePlateDemandService.java](../../jjx-server/src/main/java/com/jjx/engineering/printing/film/RoutePlateDemandService.java) 复用齐套同一候选口径；`EngineeringRoutingServiceImpl` 提交/批准、`ProductWorkSpecVersionService.publish` 触发；`FilmDemandService.released` → `closedForStyles` 关闭；事件变量登记在 `EventVariableRegistry`。
5）迁移 [432_route_missing_plate_notice.sql](../../jjx-docs/sql/migrations/432_route_missing_plate_notice.sql)：仅新增一条 `sys_event_config`（幂等），无表结构变更，已记账并归档到 `migrations/applied/`。

## 验证

1）后端：`mvn -o -q -DskipTests compile` 退出 0；新增 `PrintChainServiceTest` 4 项、`RoutePlateDemandServiceTest` 4 项、`RoutingPrintSingleStyleTest` 2 项全通过（JDK 21；JDK 25 下 Mockito 无法内联 mock，非代码问题）。SQL 形状在真实 MySQL 只读执行通过。
2）前端：`npx vue-tsc --noEmit` 退出 0；`npm run check:status-enums` 新增 0（存量 105 处）；`routePrintSave.spec.ts` 6 项全过；`src/views/product/route` + `src/components/printing` 共 101 项通过、1 项失败（`PrintFilmMultiSelector.spec.ts` 既有失败，单文件复跑同样失败，本任务未改该组件）。
3）基线既有失败（非本任务引入，HEAD 复现）：`PrintingSpecSnapshotTest` 2 项（旧图案版本路径在 HEAD 即被 `LegacyPrintingRetirement` 拒绝）；`PrintKitService` 相关 2 项因 `dieUsageWarnings` 字段未注入 NPE。
4）未验证：浏览器实点、真实网版放行后的通知/待办关闭联调、服务重启（本次未启停服务）。上线需重启后端。

## 遗留

1）打样工序仍可多选样式，未同步本口径（本期按用户指定只改工艺路线）。
2）同一块网版被两道工序共用的用版占用规则未改；一行一样式后若存在一版多工序同时生产，开工占用仍会拦第二道。
3）路线页行内「未晒版」标记/汇总未做；当前缺版可见性来自链选择器标签与通知/待办。
4）生产库如已有「一行多样式」印刷行需另做拆分数据任务；当前开发库印刷行 0，无存量搬迁。
