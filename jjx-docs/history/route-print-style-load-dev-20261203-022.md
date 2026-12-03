# 印刷工序印序带出样式名称与从样式批量加载（dev-20261203-022）

2026-12-03。承接 dev-20261203-020（c4f036ac）的链式单选：用户确认「印序就是样式的名称（如 反印黑色）」，并采纳从样式批量加载。

## 口径

1）印序带出：选中链时，行内印序为空、或仍等于上一次绑定的样式名 → 自动写为样式名称（样式名为空回落样式号）；人手工改过的印序不覆盖。
2）清空链：仅当印序仍等于该样式名时一并清空，手填名保留。
3）从样式加载：按当前产品取样式链，按样式归组（优先已放行可用版，其次任意版，最后无版），勾选后每个样式生成一道印刷工序；已存在样式、未挂档案样式不可选，加载时再兜底跳过。
4）生成行：印序=样式名称、色号=样式色号、目数上下限=样式目数（仅空时）、建议网版=该样式可用版；结构页签按网版版位标签映射（面板/上线/下线），无版落当前页签；草稿样式允许生成，提交审核再拦。
5）不新增后端写接口、不加表/列，生成后仍由人保存并走既有单样式/唯一/启用校验。

## 实现

1）前端共用规则 [printChain.ts](../../jjx-web/src/views/product/route/components/printChain.ts)：快照解析、样式归一、链字段生成、印序替换/清空规则、版位→页签映射；选择器与批量加载共用，避免两套口径。
2）[PrintChainSelector.vue](../../jjx-web/src/views/product/route/components/PrintChainSelector.vue) 增加 `processName` 入参与印序带出；[StyleLoadDialog.vue](../../jjx-web/src/views/product/route/components/StyleLoadDialog.vue) 新增批量勾选弹窗；[RouteItemIconEditor.vue](../../jjx-web/src/views/product/route/components/RouteItemIconEditor.vue) 工具栏加「从样式加载」、抽出 `createPrintRow`、批量生成行并同步父组件。
3）后端只补读模型字段：[PrintChainQuery.java](../../jjx-server/src/main/java/com/jjx/engineering/printing/film/PrintChainQuery.java) 返回 `plate.position`，[PrintChainService.java](../../jjx-server/src/main/java/com/jjx/engineering/printing/film/PrintChainService.java) 输出 `platePosition`；无迁移。

## 验证

1）前端：`npx vue-tsc --noEmit` 退出 0；`check:status-enums` 新增 0；新增 `printChain.spec.ts` 6 项、扩展 `routePrintSave.spec.ts` 至 9 项全过（含印序带出/手填保留/清空、批量加载与重复跳过）。
2）后端：`mvn -o -q -DskipTests compile` 退出 0；`PrintChainServiceTest` 4 项全过（含 platePosition）。
3）未验证：浏览器实点、拖拽后保存、真实产品样式量较大时的加载体验；服务重启（本次未启停）。

## 遗留

1）批量加载一次最多 50 个样式，超过用关键字缩小；如需全量选择再加分页加载。
2）版位映射按版位文本与页签标签匹配，版位写法不规范（如「PANEL」）时落当前页签，需人工调整。
3）打样工序仍保持原多选口径，未同步本规则。
