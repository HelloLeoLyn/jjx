# 油墨库存404路由重名修复

任务：dev-20261213-019；执行者：Codex；2026-12-13。Owner明确说“修复”后登记并CAS领取。

## 原因与修复

菜单26即时库存为`path=stock / route_name=Stock`；菜单480油墨库存为`path=stock / route_name=NULL`。RouterHelper原样返回route_name，前端routeHelper仅按子path兜底生成Stock；油墨管理order_num=215、库存管理=250，后注册的Stock覆盖油墨子路由。实际Vue Router内存复现：`/ink/stock`的matched=[]，`/inventory/stock`正常。

当前库只修正菜单480的route_name为InkStock并记录update_by/update_time；WHERE同时限制menu_id、父级、path、组件及原值NULL，影响1行。未改变角色权限、菜单path、即时库存配置、库存业务数据或表结构。此为单行可逆菜单配置维护，非DDL/批量订正，按现行配置维护规则免备份。审计值：Codex / 2026-12-13 21:22:29。

新增507_ink_stock_route_name.sql用于其他环境幂等补齐，按path查油墨父级，仅补NULL/空值/旧Stock；本文件未执行、未记账，不能把当前单行修正说成迁移507已执行。未修改已应用501，也未修改通用路由算法。

## 验证

按当前数据库四个真实菜单（18/26/477/480）及其排序注册Vue Router：

```json
{"path":"/ink/stock","name":"InkStock","matched":["/ink","/ink/stock"]}
{"path":"/inventory/stock","name":"Stock","matched":["/inventory","/inventory/stock"]}
```

通过computer-use检查用户当前Chrome窗口并完整导航加载`http://127.0.0.1:3000/ink/stock`，重新获取菜单路由。确认库存页标题、累计入/累计出/盘点调整/结存列及“暂无油墨流水”显示。再从菜单点击“库存管理→即时库存”，地址`/inventory/stock`，显示正常库存筛选/统计/表格；随后点击“油墨管理→油墨库存”，回到油墨库存并显示其库存页内容；切换“位置”页签显示“新增位置”、启用空位0/位置0及“没有未归类批次”。两库存入口及油墨两个页签真实浏览器通过，不仅凭HTTP200或标题判断。

本次只验证入口，不等于库存/移库/需求/合并调墨完整业务验收。未创建测试位置/批次/需求；浏览器保留在位置页签，可接续验收。

文档门禁、迁移字符集静态检查及git diff --check通过；无业务源代码改动，未跑Maven/Vitest/全项目类型检查。未启停服务，未push。其他会话的clean-test-data-log.txt未带入提交。
