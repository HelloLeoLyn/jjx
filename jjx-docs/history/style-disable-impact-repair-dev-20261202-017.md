# 样式停用影响确认缺口补齐

任务：dev-20261202-017；实施者：Codex；日期：2026-12-03。

## 授权与范围

Owner 明确授权“实施修改”“交由 Codex 接手（推荐）”，选定 A（有索引的 batch_request_id），允许本任务 root 限定只读核查迁移账本/结构及相关任务/审计，并确认现有 20261203-2051 备份用于本次迁移。接管已记录 status=1、Codex、start_time，保留 lead 原备注。未启停或重启服务。

本轮范围为停用影响机制及相应启停、档案/工程新增引用入口、前端交互、定向测试、迁移和本任务文档；不改生产开工/齐套规则，不改历史快照、实体片或网版绑定，不清理旧表或备份。

## 实现与分层

后端维护唯一的停用编排、候选资格、产品限制、版本校验和审计规则。DisableImpactCoordinator 接收 Root 与 DisableImpactProvider，统一事务、规范化请求指纹、锁后重读、默认处置和前后值审计；各提供者处理档案、实体片、网版、规范和工序影响。新提供者通过注册扩展，协调器无类型分支。只读对象保持也留下批次履历。

旧 /disable 和编辑写状态均不能绕过确认；草稿可以停用，停用后重新启用要求原因和预期版本，并记录谁/何时/原因。幂等先核对回执再检查当前状态；同请求重试返回原结果，不同内容409。并发相同请求只生效一次，跨对象复用同号冲突时回滚失败方。

只读路线允许保持、禁止换绑；草稿/被拒非现行路线可换绑。目标须同产品（源产品为空才不限制）、ACTIVE，路线还须同档案。档案新增目标与其草稿路线可在同一事务换绑。路线只调整两份样式引用，不重算 meshMin/meshMax、张力等独立要求。规范先匹配每份快照再按版本去重，网版兼容 styleId/styleNo 引用。

新档案关联和新工程绑定拒绝停用样式；既有档案引用、历史定版读取继续保留。样式链搜索排除停用样式。出片响应及页面给停用样式提示，不阻断出片。生产开工与齐套沿用独立任务的实现。

前端仅维护交互、默认未改/已确认标记、逐行只读与说明、搜索分页、请求重试和旧响应保护；弹窗 adapter 及标准 id/no/editable 分组允许扩展，不在前端复制候选资格规则。后台在提交时再次校验。

查询归属：影响及候选 DTO 查询在 FilmQuery，档案采用单表主对象 + 关联ID/数量批量查询；候选按 style.status/product_id/主键过滤并分页，关联表使用主键(film_id,style_id)与 idx_film_style_style，路线按 routing_id/主键锁定。写入分别在样式、档案、路线、维护履历 Repository，未新增跨聚合 JOIN。

## 数据库迁移

目标库 jjx_erp_db；执行前账本与目录最大均为433，取号434。434_style_disable_audit_batch.sql 通过 scripts/db-migrate.sh 唯一入口执行、记账回查及同名归档。新增 engineering_resource_maintenance.batch_request_id VARCHAR(64) NULL、utf8mb4_unicode_ci；非唯一索引 idx_maintenance_batch(batch_request_id,resource_type,resource_id)。保留 uk_screen_event_request(request_id) 唯一键，不回填或修改历史审计。

手工备份：jjx_erp_db_backup_20261203-2051_before-commit-20261203.sql，7,296,064字节、152张表，不含 hr_employee。SHA256=f9a904476d509ab1afe975d105b6fb8b3d2277cf405e58f5715ecc1c2a6a534f。未生成备份、未维护备份索引，未删除现有备份。

已回查 ops.schema.version=434、ops.schema.applied包含434；ops.schema.file.434 指纹与归档文件一致：7dee5c04ed7862198f68f5d36f37bb1bbd758484e7bfc3d4e9d9c7670729da2b。列与新索引、原唯一索引均存在。正式业务行未作为测试数据修改。

## 验证与边界

JDK21，mvn -o -f .tmp/disable017-pom.xml 定向测试（Maven堆1536MiB，测试JVM768MiB）；隔离构建目录避免覆盖运行产物。43例通过，无跳过：协调器3、停用事务12、引用辅助6、工程绑定6、档案选择4、删除8、链读服务4。MySQL真实SQL/事务测试使用连接内临时表遮蔽正式表，验证停用/换绑/审计与失败回滚；H2独立库验证并发幂等、唯一键冲突回滚和新增对象提供者，不宣称为生产库并发实测。

首轮MySQL临时表测试触发同表重复引用1137，档案影响查询改为单表+批量组装后通过；测试另补历史快照固定夹具及既有齐套依赖替身。重试结果按JSON结构比较（MySQL JSON会重排键），不依赖对象数字包装类型或键序。

前端30例通过：停用弹窗11、生命周期/档案选择3、印刷链7、路线保存9。Windows Job Object整棵进程树1GiB、单worker、120秒；真实组件结合模拟接口，不是浏览器后端联调。vue-tsc --noEmit（3072MiB）及 vite build（输出 .tmp/disable017-dist）退出0。状态枚举新增0，文档与迁移collation门禁按交付前输出记录。

迁移脚本退出0并已执行/记账，但其表数基线复核失败：当前库仍有 print_artwork、print_artwork_version、print_film、print_film_copy、print_film_copy_pattern、print_film_pattern、print_film_request、print_style 八张已退役旧表，既未获现行批准也不在清理清单。本轮只新增审计列/索引，未创建这些表；未擅自删表、改基线或清理脚本。备份目录原有两份SQL，本轮未扩张也未越权删除。

运行态页面实点、正式停用/重新启用及独立验收未做。后端更新需由Owner操作服务生命周期。任务回写待审核不代表Owner验收通过。

## 文件清单

本轮业务实现26个文件，测试7个文件；另迁移434及本任务文档。精确清单如下（提交仅包含本任务文件）。

- `jjx-server/src/main/java/com/jjx/engineering/printing/film/DisableImpactCoordinator.java`
- `jjx-server/src/main/java/com/jjx/engineering/printing/film/DisableImpactProvider.java`
- `jjx-server/src/main/java/com/jjx/engineering/printing/film/DisableImpactSupport.java`
- `jjx-server/src/main/java/com/jjx/engineering/printing/film/FilmCommands.java`
- `jjx-server/src/main/java/com/jjx/engineering/printing/film/FilmController.java`
- `jjx-server/src/main/java/com/jjx/engineering/printing/film/FilmEngineeringService.java`
- `jjx-server/src/main/java/com/jjx/engineering/printing/film/FilmQuery.java`
- `jjx-server/src/main/java/com/jjx/engineering/printing/film/FilmService.java`
- `jjx-server/src/main/java/com/jjx/engineering/printing/film/FilmStyleDisableImpactProvider.java`
- `jjx-server/src/main/java/com/jjx/engineering/printing/film/FilmStyleImpactRepository.java`
- `jjx-server/src/main/java/com/jjx/engineering/printing/film/MaintenanceAuditRepository.java`
- `jjx-server/src/main/java/com/jjx/engineering/printing/film/PrintChainQuery.java`
- `jjx-server/src/main/java/com/jjx/engineering/printing/film/ReadonlyStyleDisableImpactProvider.java`
- `jjx-server/src/main/java/com/jjx/engineering/printing/film/RoutingStyleDisableImpactProvider.java`
- `jjx-server/src/main/java/com/jjx/engineering/printing/film/RoutingStyleImpactRepository.java`
- `jjx-server/src/main/java/com/jjx/engineering/printing/film/StyleDeletionRepository.java`
- `jjx-server/src/main/java/com/jjx/engineering/printing/film/StyleDisableImpactConfiguration.java`
- `jjx-server/src/main/java/com/jjx/engineering/printing/film/StyleDisableImpactService.java`
- `jjx-server/src/test/java/com/jjx/engineering/printing/film/DisableImpactCoordinatorTest.java`
- `jjx-server/src/test/java/com/jjx/engineering/printing/film/FilmEngineeringTest.java`
- `jjx-server/src/test/java/com/jjx/engineering/printing/film/FilmStyleSelectionTest.java`
- `jjx-server/src/test/java/com/jjx/engineering/printing/film/StyleDisableImpactServiceTest.java`
- `jjx-server/src/test/java/com/jjx/engineering/printing/film/StyleDisableImpactTransactionTest.java`
- `jjx-web/src/api/product/film.ts`
- `jjx-web/src/components/printing/__tests__/styleDisableImpact.spec.ts`
- `jjx-web/src/components/printing/__tests__/styleLifecycle.spec.ts`
- `jjx-web/src/components/printing/FilmBindingSelector.vue`
- `jjx-web/src/components/printing/StyleDisableImpactDialog.vue`
- `jjx-web/src/enums/product/film.ts`
- `jjx-web/src/views/product/film/model/films/components/FilmFormDialog.vue`
- `jjx-web/src/views/product/film/model/films/index.vue`
- `jjx-web/src/views/product/film/model/styles/index.vue`
- `jjx-web/src/views/product/route/components/PrintChainSelector.vue`
