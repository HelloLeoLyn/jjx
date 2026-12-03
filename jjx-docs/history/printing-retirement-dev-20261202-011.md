# 印刷阶段二退役实施与验证记录

任务：dev-20261202-011「印刷新模型：阶段二收尾（工程侧切换与旧表下线）」。
日期：2026-12-03。执行者：Codex。状态：迁移430已执行、运行态复验通过；执行者收尾后交待审核，独立验收仍由Owner/验收人完成。
授权分两步：前轮用户“允许补齐退役代码和迁移草案”；本轮用户“我已经重启后端服务和数据库表备份。你可以继续了”，已在部署和备份核验后执行原计划的旧表物理下线。服务由用户重启，本轮agent没有启停服务。

## 已交付的行为

1）新用版历史由 FilmEngineeringQuery 单表查询 print_use_segment，再按主键批量 IN 读取网版、网框标签；不再无条件 JOIN 旧图案、版本表。快照原文不修改，旧身份列保留。
2）路线明细移除旧图案、版本及版框关联，保留路线内排序与标准工序展示的既有查询；改动后查询三表。版框标签在服务层调用读模型批量组装。打样明细改为单表读取，再统一补版框标签。filmId、filmStyleJson、已执行快照不改变。
3）规范新发布只接受 FILM 印刷绑定；历史发布版本仍直接读取冻结快照，不从当前档案重算。产品齐套只检查新路线绑定；工单遇到旧印刷绑定标记 RETIRED，开工闸明确拦截，不能借未核验兼容分支继续开工。
4）旧图案、拼版、出片申请、网版图案接口的全部读写由拦截器返回410；旧维护服务、图案仓储及旧身份找版调用在 SQL 前拒绝。旧版本搜索回落封闭，新生产上下文按冻结 FILM 绑定找版保留。旧逾期申请通知不再生成或重投。
5）附件旧来源 print_artwork_version 停止解析/读写；字典识别键保留。新来源 print_film 实际对应新 film，film-style 对应 style，均保留。解除保护增加新 film/film_copy 的设计文件与 style 图片硬引用。

这些规则均在后端实现，前端没有新增状态、字段或第二份判定。部分已封闭旧模块的私有 SQL 实现保留，但公共入口先抛410；保留不代表仍支持查询。PrintStyleService.next、seriesForProducts、JSON工具等共享能力未封闭，仍供新网框/绷网编号使用。

## 验证证据与边界

定向测试：FilmEngineeringTest、FilmEngineeringMysqlTest、SampleFilmBindingTest、LegacyPrintingRetirementTest、LegacyPrintingRetirementMysqlTest、FilmStyleSelectionTest。

- 新核心真实 MySQL 随机隔离 schema：制版/不同人员检验放行、覆盖和参数筛选、生产用版与历史列表、在用处置拒绝、通知备用版与并发占用。
- 另一个随机隔离 schema 不建八张旧表：实际 MyBatis 路线/打样查询、新附件硬引用保护均执行；不是只检查 SQL 字符串。
- 草案只在该隔离 schema 测试：建立真实旧表结构及14条真实外键；缺同连接显式确认、旧表有行、外围旧身份残留、未知外键四个反例全部停止，旧行/约束不被删除；移除测试夹具后可正常下线空旧表并幂等重跑，保留新表行数；查询仍正常。
- 连接内临时表验证档案与样式新建/编辑；不会落正式业务行。

实际测试命令（临时 POM 将 testSourceDirectory 限制到上述六类；生产源码完整编译）：

```bash
JJX_FILM_ENGINEERING_MYSQL=1 JJX_FILM_PICKER_MYSQL_TEST=1 MAVEN_OPTS=-Xmx768m timeout 300 mvn -q -f .tmp/printing011-followup/test-build/pom.xml -DargLine=-Xmx512m test
```

最终27项全部通过（0失败/0错误/0跳过），其中12项执行MySQL隔离schema或连接内临时表。完整生产源码编译与隔离路径Spring Boot打包通过；check:docs、check:migration-collation、check-model-baseline、git diff --check均退出0。没有前端改动，未重跑vue-tsc。

待部署包：`.tmp/printing011-followup/test-build/target/jjx-server-1.0.0.jar`，SHA256：`320ba5de4f574dd2e420df224627ed4a2006d06e82eca390dd010af942b29ece`。没有覆盖运行服务正在引用的target包。常规 Maven testCompile 当前被 InkBatchMysqlTest.java:37、InkBatchServiceTest.java:19 的 InkBatchCommands.Save 构造参数不匹配挡住；本卡未修改这两个文件，不将临时定向通过写成整仓测试通过。旧模型维护行为测试不属于本轮执行集合，退役行为以新增合同测试为准。

前一运行包已通过 QA011 业务链：档案4/样式5、底片2、版1由gudy检验放行、路线1、规范发布1、样品工序1完成；用户新建BLACK测试罐后，工单3与执行1正常开工并写用版段1。用版已结束，执行/工单暂停；冻结快照未改，库存流水仍0。这是前一包的证据，不能代替本次退役包部署后的运行态复验。本机无中文字体，浏览器PDF结构通过，纸张和中文字形未验。

## 下线草案

路径：[430_retire_legacy_printing.sql](../sql/migrations/drafts/430_retire_legacy_printing.sql)。430只是本次准备时的候选号；当时目标账本、迁移目录最大号均429。草案放 drafts/，db-migrate.sh 不会自动发现或执行。正式提升前必须重新查号。

目标八表：print_artwork、print_artwork_version、print_style、print_film、print_film_pattern、print_film_copy、print_film_copy_pattern、print_film_request。准备时均0行，14条外键对应15个列引用（不是15条约束）。

草案检查所有旧表为空、外部旧身份引用为空、旧附件/产品关系无残留、外键在明确白名单内；全部前查通过才删除外键及空旧表。保留新表、历史快照、旧身份列、网版/用版实体和库存。禁止关闭外键检查，没有业务数据 UPDATE/DELETE。

正式执行仍需完成：部署退役包并复验所有实例没有旧查询/写入；Owner手工最新全库备份（排除 hr_employee）；Owner明确允许物理下线；再次核对行数、依赖和迁移编号，提升经审阅的正式文件，通过 db-migrate.sh 执行/记账/归档。原始草案要求同一 mysql 连接设置 @jjx_allow_legacy_printing_retirement=1；批准后提升正式文件时加入该 SET，不能在另一连接设置后直接运行，更不能绕过迁移入口。这是执行前的门槛记录；本轮实际完成情况见下文“正式下线结果”。

DDL不具备事务回滚。中途停止后可能保留专用辅助存储过程；重试草案会先清理再创建。正式下线后不能只把 legacy-read-only=false 恢复入口，需恢复审阅过的应用版本及用户备份；已应用427文件中旧配置回退说明属于历史阶段，不适用于本次退役版本。

## 复验与交接

退役包部署后：检查新路线1/规范发布1/打样历史1/实际用版历史1的读取与打印，核对FILM冻结身份；四类旧入口GET与POST均410，新档案/底片/候选仍可访问；附件设计文件不能直接解除；生产旧版本规范不能开工；无新旧双写。服务重启需要另一次明确授权，未在本次自行进行。

对象与原始接口/浏览器证据在 .tmp/printing011-followup/；该目录忽略且为临时证据，本报告与任务description保存稳定结论。QA对象不清理、不改权限、不新增账号、不修改现有业务档案。

## 正式下线结果

2026-12-03，用户完成后端重启和手工备份并明确允许继续。核验Java pid820941于11:39启动；四类旧GET与POST共8个入口实测均410。路线1、规范发布1、打样工序1、网版1、用版历史1、新档案4、产品3/工单3齐套及候选均200；网版已放行，工单与执行维持暂停，用版历史已正常关闭。

用户备份 `jjx-docs/sql/backups/jjx_erp_db_backup_20261203-1141.sql`：7233330字节、156张表，结束标识存在，排除hr_employee。SHA256：`fbfe6b12c1c6f843afa5418e23e6a2c09a77a3689bc0bfb2703c1bb70be7e4db`。未自动生成备份，也未把用户备份/日志变动纳入本次提交。

正式迁移：[430_retire_legacy_printing.sql](../sql/migrations/applied/430_retire_legacy_printing.sql)。提升前账本及迁移目录最大429；正式文件在已审阅草案基础上只增加批准说明及同连接显式确认。执行命令：

```bash
bash scripts/db-migrate.sh 430_retire_legacy_printing.sql --yes --task dev-20261202-011 --backup jjx-docs/sql/backups/jjx_erp_db_backup_20261203-1141.sql
```

退出0，正常记账、回查、同名归档。目标库 `ops.schema.version=430`，`ops.schema.file.430` 中文件名及SHA256一致：`4da4b18bc2e3b7f976d2fd83781bf8e58328abb3dad994260a9f5c9779ddb346`。八张旧表及14条关联外键已不存在，辅助过程清理完毕，没有关闭外键检查或订正业务数据。

下线后重复执行上述全部运行态查询与旧入口反例，结果一致。规范printingItems、样品executionSnapshot和用版snapshot的标准化JSON摘要前后一致；另外对QA档案、样式、档案样式关系、底片、底片样式关系、网框、绷网、网版、用版段、路线行、打样行、规范明细共12类持久事实逐表SHA256比对一致。库存流水前后均0。

发布版打印页下线前后均在真实浏览器打开，保留五栏、冻结BLACK与工序名，无pageerror/失败请求；分别输出PDF和截图。仍未验证纸张实际出纸和中文字形，不把浏览器输出当作物理打印确认。

旧表删除后测试不能再依赖目标库旧表结构：`LegacyPrintingRetirementMysqlTest` 改用 `src/test/resources/printing/legacy-retirement-fixture.sql`，仅保存备份中的8张旧表建表结构和14条外键，**不含任何业务行**，只在随机测试schema加载。测试中的新表结构继续从目标库LIKE复制；正式库没有恢复旧表。`scripts/model-baseline.json` 仅删除本次8张旧表的基线/批准项，保留两个既有库存表存量提醒；没有扩张基线或批准新表。

本次代码外的其他会话油墨文件已有独立提交，本任务不改动、不混入；测试准备与门禁只属于印刷退役收尾。新增的测试夹具和文档不需要再次部署后端。

最终回归使用常规POM执行（已不需临时POM；此前油墨测试构造参数问题已随其他会话提交修复，本卡未改其文件）：

```bash
JJX_FILM_ENGINEERING_MYSQL=1 JJX_FILM_PICKER_MYSQL_TEST=1 MAVEN_OPTS=-Xmx768m timeout 300 mvn -q -f jjx-server/pom.xml '-Dtest=FilmEngineeringTest,FilmEngineeringMysqlTest,SampleFilmBindingTest,LegacyPrintingRetirementTest,LegacyPrintingRetirementMysqlTest,FilmStyleSelectionTest' -DargLine=-Xmx512m test
```

退出0，6类共27项通过，0失败/0错误/0跳过；包含固定旧结构夹具在正式旧表已不存在时的退役反例与幂等测试。testCompile完整通过，只执行上述定向测试，未声称整仓用例全跑。docs、迁移字符集、模型基线及git空白门禁均通过。运行态和打印前后复验分别存为retirement-runtime-{before,after}.json、retirement-db-{before,after}.json、retirement-print-{before,after}.json。本次仅增加迁移/测试/夹具/基线和记录，生产Java代码延用246eefb8，无需再次重启。
