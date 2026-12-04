# 路线缺版按样式反查漏行修复（dev-20261204-010）

2026-12-04。B 批做到网版合格放行后，V1.0 的两条「待晒版」待办没有自动关闭；核对发现是后端按样式反查路线的 SQL 在 MySQL 8.4 上返回空集。

## 现象与证据

1）网版 A001-261204-01 已于 15:16:30 放行（RELEASED、有来源、覆盖样式 1~5），但 `sys_task` 中 `printing.route.missingplate` 两条待办仍为 0。
2）只读复现（jjx_ro）：
   A) `... WHERE i.film_id IS NOT NULL AND JSON_VALID(i.film_style_json) AND EXISTS (JSON_TABLE(... styles ...))` → **0 行**；
   B) 去掉 `JSON_VALID` 的同一查询 → 返回 routing_id 1、2；
   C) `JSON_VALID` 单独取值却是 1（列已是 JSON 类型）。
   即 JSON 列上 `JSON_VALID` 与相关 `JSON_TABLE` 同时出现时，MySQL 8.4 的执行结果错误。

## 修复

1）[FilmEngineeringQuery.java](../../jjx-server/src/main/java/com/jjx/engineering/printing/film/FilmEngineeringQuery.java) 的 `routingIdsByStyles` 去掉多余的 `JSON_VALID` 条件（列本身就是 JSON；NULL 由 JSON_TABLE 自然不产出行），并加注释说明原因。
2）该查询同时被「放行后关闭待办」`closedForStyles` 与「洗版/报废后重算」`resourceChanged` 使用；修复前这两条链路都命中不到路线。

## 验证

1）`mvn -o -q -DskipTests compile` 退出 0；`RoutePlateDemandServiceTest` 6 项、`PrintChainServiceTest` 4 项通过。
2）只读 SQL：修复后的查询返回受影响路线（1、2）。
3）运行态未验：需重启后端后重跑 B 批步骤 6/7；修复前已产生的两条待办仍在，下一次网版放行（closure）会一并完成。

## 后续

1）B 批继续：洗版 → 应重新生成缺版提醒（新周期 `res:plateId:wash`）；再放行备用版 → 提醒与旧待办一起关闭。
2）绷网张力按实物填；本轮填 5 N/cm，路线未设张力要求，因此不拦截；如路线填了张力要求，保存与齐套会按该范围校验。
