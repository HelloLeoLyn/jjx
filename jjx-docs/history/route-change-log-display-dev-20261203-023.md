# 工艺路线变更流水：印刷展示序号、样式身份与可读差异（dev-20261203-023）

2026-12-03。用户反馈：修改印刷工序后，业务事件流出现「新增工序:反印大保护膜（面板第10道）」等描述——序号是面板装配+印刷的连续存储序号（10~14），页面印刷页签显示 1~5；且流水不写样式身份，绑定变化显示 ID 与整段 JSON。

## 口径

1）展示序号与执行顺序分离：流水按「结构 + 大类」独立计数——面板装配第1..N道、面板印刷第1..N道；`process_order`/`workflow_seq` 存储值不动（工单执行顺序仍按装配 1..9 → 印刷 10..14）。
2）印刷行标签带样式身份：`新增工序:反印大保护膜（面板印刷第2道，样式 ST-2612-0005 反印大保护膜 · 菲林 PF-2612-001）`；样式身份取 `film_style_json` 冻结快照，历史行无快照时退回旧文案。
3）字段差异可读：`样式`、`菲林档案`、`建议网版` 显示样式号/名称、档案号、版号的前后值；不再输出 `样式快照:{...}` 整段 JSON 和纯 ID。
4）工时后缀只在大于 0 时显示，不再出现「人工0/机器0」。
5）从样式加载按样式号升序（自然排序，ST-...-0002 在 0010 前）。

## 实现

1）[EngineeringRoutingServiceImpl.java](../../jjx-server/src/main/java/com/jjx/product/service/impl/EngineeringRoutingServiceImpl.java)：`buildRoutingDiff` 增加展示序号计数器与旧行展示序号（按 workflow_seq/process_order 重排）；`routingItemLabel` 按大类区分「面板印刷」；新增 `StyleInfo` 解析、`styleText/filmText/plateText`（版号按需查一次并缓存，匹配探测阶段不查库）；`hoursSuffix` 只收正数工时。
2）前端 [printChain.ts](../../jjx-web/src/views/product/route/components/printChain.ts) 新增 `sortChainsByStyleNo`，[StyleLoadDialog.vue](../../jjx-web/src/views/product/route/components/StyleLoadDialog.vue) 加载结果按样式号升序。
3）不新增表/列、不迁移、不改执行顺序数据。

## 验证

1）后端：`mvn -o -q -DskipTests compile` 退出 0；新增 `RoutingChangeLogTest` 2 项通过（印刷第1/2道与样式身份、无 0 工时；改绑显示 `样式:ST-...→ST-...`、`菲林档案:PF-...→PF-...`、`建议网版:PL40→PL41`，不再出现 styles JSON）。
2）前端：`vue-tsc --noEmit` 退出 0；`printChain.spec.ts` 7 项、`routePrintSave.spec.ts` 9 项通过（含样式号自然升序）；`check:status-enums` 新增 0；`check:docs` 通过。
3）未验证：浏览器实点一次真实修改（历史流水不会重算，只影响之后的修改记录）；服务重启未执行。

## 遗留

1）历史变更流水保持原样，不回填改写。
2）工单执行/规范打印仍按真实执行顺序（装配→印刷连续序号），本次只统一「业务事件流」与印刷页签的展示口径。
3）建议网版显示版号依赖版存在；版被删除时显示 `网版#id`。
