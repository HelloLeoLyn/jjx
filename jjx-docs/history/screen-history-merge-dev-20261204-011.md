# 网版作业历史合并框/版记录与可读动作说明（dev-20261204-011）

2026-12-04。用户反馈 A001 的“操作历史”看不懂：框详情只显示网框动作（新建/绷网），看不到制版/放行/洗版；动作列是英文码，说明列常为空。

## 口径

1）网框详情「维护历史」合并显示两类记录：本框动作（SCREEN_FRAME）与挂在该框下的所有网版动作（SCREEN_PLATE），按操作时间排序。
2）动作列转中文：新建网框/编辑网框/编辑备注/绷网/转维护/恢复可用/报废网框/清洁；制版/检验放行/检验不合格/洗版/报废网版。
3）说明列补摘要：制版写「版号 · 位置 · N 个样式」；绷网写「绷网编号（目数 / 张力）」；放行/不合格/洗版/报废保留原检验记录或原因；其余按动作+资源名回填。
4）网版详情接口同样返回可读动作与说明，不改变原有字段与接口路径。

## 实现

1）[ScreenView.java](../../jjx-server/src/main/java/com/jjx/engineering/printing/screen/ScreenView.java)：history 查询改为框+版合并（框模式下用子查询取该框全部网版 id）；Java 侧补 `actionLabel/resourceName/description`；版信息（版号、位置、来源样式数）与绷网信息（编号、目数、张力）按需批量取，不引入 JSON SQL 函数（保持 H2 测试兼容）。
2）[print-resources/index.vue](../../jjx-web/src/views/engineering/print-resources/index.vue)：历史表格新增“资源”列（网框/网版 + 编号），动作列显示 `actionLabel`，说明列加宽。
3）[ScreenRemarkTest.java](../../jjx-server/src/test/java/com/jjx/engineering/printing/screen/ScreenRemarkTest.java)：H2 夹具补 `plate_no/sources_json` 两列（生产表已有，测试夹具缺失会导致历史增强查询失败）。
4）新增 [ScreenViewHistoryTest.java](../../jjx-server/src/test/java/com/jjx/engineering/printing/screen/ScreenViewHistoryTest.java) 覆盖合并、中文动作、制版/绷网摘要与原因保留。

## 验证

1）后端：`mvn -o -q -DskipTests compile` 退出 0；`ScreenViewHistoryTest` 1 项、`ScreenRemarkTest` 5 项、`ScreenLifecycleTest` 5 项（2 跳过）、`ScreenProxyRegressionTest` 4 项（4 跳过），合计 15 项运行、0 失败。
2）前端：`vue-tsc --noEmit` 退出 0。
3）MySQL 只读复跑新查询：A001 返回 5 条历史（新建/绷网/制版/放行/洗版），版信息与绷网信息可关联。
4）未验证：浏览器实点（需重启后端）；B 批洗版/放行重算仍待重启后验证。

## 遗留

1）历史行本身不重算、不删除；只在新查询时补可读字段。
2）旧数据中 description 为空的记录会显示按动作生成的摘要（如“新建网框 A001”）。
