# 印刷建议网版结构核对与流水展示顺序（dev-20261203-029）

2026-12-04。承接前一轮复盘：保存时的建议网版只校验“版覆盖该样式”，不校验版位与目数/张力；变更流水的“顺序”仍写存储序号（10→11），与展示的“面板印刷第1道”冲突。

## 口径

1）保存/提交时对建议网版做静态结构核对：版面覆盖该样式；版位与工序结构（面板/上线/下线）一致，若印刷要求里显式写了 position 则以要求为准；目数、张力落在 `meshMin/max`、`tensionMin/max` 内。
2）只做静态参数核对，不看网版此刻能否领用（洗版、框维护、绷网停用仍由齐套和开工复核）；未选建议网版不校验。
3）变更流水的“顺序”改为展示序号：同一结构同大类内比较，显示「展示顺序 1→2」；删除存储序号（process_order/workflow_seq）的对比行，避免与“第1道”混用。
4）`defaultPlateNo` 回读已存在（`getRoutingItems` 用 `plateLabels` 批量回填版号/框号），本轮核实无需改动。

## 实现

1）[FilmPlateService.java](../../jjx-server/src/main/java/com/jjx/engineering/printing/film/FilmPlateService.java)：新增 `requireEngineeringCompatible(plateId, snapshot, requirements, structurePosition)`，在 `requireCovers` 之后核对版位、目数、张力；缺绷网记录且要求带目数/张力时拒绝。
2）[EngineeringRoutingServiceImpl.java](../../jjx-server/src/main/java/com/jjx/product/service/impl/EngineeringRoutingServiceImpl.java)：保存/提交把 `processCategory` 映射成版位文案传入；`buildRoutingDiff` 移除存储顺序对比，改记「展示顺序」。
3）无表结构变更、无数据迁移；不改 `process_order`/`workflow_seq` 与执行顺序。

## 验证

1）后端：`mvn -o -q -DskipTests compile` 退出 0；新增 `FilmPlateCompatibilityTest` 5 项（版位不符、目数偏低、张力超范围、匹配通过、无要求不读绷网）；`RoutingChangeLogTest` 增至 3 项（新增“重排只记展示顺序”）；`RoutingPrintSingleStyleTest` 2 项；合计 10 项全过。
2）文档/门禁：`check:docs` 通过；本轮无前端改动。
3）未验证：浏览器实点保存拦截提示；服务未重启。

## 后续

1）缺版提醒重算（洗版/报废后）、待晒版汇总入口、批量加载跨页签提示/全选/上限，已登记待开始卡 `dev-20261203-030`。
2）打样同步“一道工序一个样式”仍待单独评估。
3）运行态需重启后端并重新构建前端后复核。
