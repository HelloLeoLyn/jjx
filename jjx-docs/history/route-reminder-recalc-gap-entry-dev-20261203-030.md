# 缺版提醒随资源处置重算、待晒版汇总与批量加载体验（dev-20261203-030）

2026-12-04。承接 029 复盘后的 030 卡：网版洗版/报废/检验失败后已批准路线不再提醒；缺版只在通知里、没有页面入口；批量加载跨页签不可见、一次 50 个上限、没有全选。另按用户要求把 admin 加入 role 17，使管理员也能收到路线待晒版提醒。

## 口径

1）资源处置重算：网版洗版、报废、检验失败时，按该版覆盖的样式反查受影响路线，重算缺版；仍缺则按“处置事件”新周期（`res:plateId:action`）重新提醒，不满足时不动原提醒。放行仍走原有自动关闭。
2）待晒版汇总：只统计**当前已批准**路线（`approve_status=3 AND is_current=1`），逐条按冻结绑定重算，列出产品/路线/工序/样式/档案/缺口状态（未晒版、有版未放行）。只读，不写台账、不发通知。
3）批量加载：弹窗加「全选可选」，单次上限 50→200；加载后自动切到第一个新增行所在结构页签，避免“加到别的页签看不见”。
4）接收人：事件配置仍为 role 17；admin 追加 role 17（sys_user_role 一行），管理员可用同一事件接收。

## 实现

1）[RoutePlateDemandService.java](../../jjx-server/src/main/java/com/jjx/engineering/printing/film/RoutePlateDemandService.java)：新增 `resourceChanged`（处置后重算+新周期）与 `summary`（汇总分页），缺口行补 `styleName/filmNo`；提醒入队逻辑抽出 `queue` 供提交/发布与处置共用。
2）[FilmDemandService.java](../../jjx-server/src/main/java/com/jjx/engineering/printing/film/FilmDemandService.java) 新增 `resourceChanged`；[ScreenWorkflowNotifications.java](../../jjx-server/src/main/java/com/jjx/engineering/printing/screen/ScreenWorkflowNotifications.java) 对 wash/scrap/fail 调用；[FilmEngineeringQuery.java](../../jjx-server/src/main/java/com/jjx/engineering/printing/film/FilmEngineeringQuery.java) 新增 `routesForPlateGaps`；[FilmEngineeringController.java](../../jjx-server/src/main/java/com/jjx/engineering/printing/film/FilmEngineeringController.java) 新增 `GET /engineering/printing/route-plate-gaps`（`engineering:film:view`）。
3）[PrintChainService.java](../../jjx-server/src/main/java/com/jjx/engineering/printing/film/PrintChainService.java) 单页上限 200；前端 [StyleLoadDialog.vue](../../jjx-web/src/views/product/route/components/StyleLoadDialog.vue) 加全选、pageSize 200；[RouteItemIconEditor.vue](../../jjx-web/src/views/product/route/components/RouteItemIconEditor.vue) 加载后切页签。
4）前端新增 [RoutePlateGapDialog.vue](../../jjx-web/src/views/product/route/components/RoutePlateGapDialog.vue)，工艺路线列表工具栏加「待晒版」入口。
5）DB：`sys_user_role` 追加 admin(1)→role17；无表结构变更、无迁移。

## 验证

1）后端：`mvn -o -q -DskipTests compile` 退出 0；`RoutePlateDemandServiceTest` 6 项（新增处置重算周期、汇总行样式/档案/状态）、`PrintChainServiceTest` 4 项、`FilmPlateCompatibilityTest` 5 项，共 15 项通过。
2）前端：`vue-tsc --noEmit` 退出 0；路由目录 vitest 38 项通过；`check:status-enums` 新增 0；`check:docs` 通过。
3）未验证：真实洗版/报废后的通知与待办关闭（需要完整网版资源链）、浏览器实点汇总入口与全选、服务重启（未启停）。

## 遗留

1）汇总只覆盖当前已批准路线；草稿/待审路线不列入。
2）打样同步「一道工序一个样式」仍待单独评估。
3）通知角色调整只在 admin 上做；其他岗位按实际需要在系统事件配置/角色里维护。
