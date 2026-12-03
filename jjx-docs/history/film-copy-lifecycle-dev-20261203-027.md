# 菲林片从申请开始建档与完整生命周期履历实施

任务 dev-20261203-027；实施者 Codex；日期2026-12-03。Owner 明确选择菲林片表贯穿全生命周期并授权“可以实施”；root核查本次相关结构/申请/片/任务经许可，迁移授权及最新手工备份完成均已确认。未启停服务。

## 最终行为

申请必须1至5000整数张，申请时创建固定片号、REQUESTED记录和内容快照；同批仍由biz_request归组，片本身为状态真源。每条片覆盖样式在申请时确定，冻结当时档案设计图与样式事实。

回片从申请中选择已有片ID与版本，原片号保留，只更新实际位置/尺寸/材质/厚度、received_time及状态；不新插一批片。单片取消保留CANCELLED记录，已回实物不可取消。全取消申请为CANCELLED；部分回片/取消且仍待回为PARTIAL；无待回且含取消为CLOSED，全部回齐为DONE。后续封存/销毁不扣回片历史事实。

拆片只允许AVAILABLE/REMAINING，锁定母片并校验实际剩余覆盖；母子都写履历，子片保存parent_copy_id和自己的档案/设计图，内容承接母片冻结事实。拆尽为EXHAUSTED，不再计可用。取消、封存、销毁均要求原因、版本和幂等请求号。

维护履历只追加，前后状态、内容/位置、操作人、时间、原因与批次可查；幂等总回执独立于逐片事件。所有业务变动、申请进度和履历在同一事务中。旧直接出片/回片/拆片入口委托新服务，没有保留旧“回片新建片”的第二条写路径。

前端枚举新增申请中、已取消、已拆尽以及申请“已结束（含取消）”；菲林片列表展示申请号及按状态允许的操作，履历抽屉展示状态时间线、冻结内容、母片与子片跳转；回片弹窗勾选原片，不允许改片号。请求重试复用操作号，新申请重新开窗使用新号；关闭/切换申请或片号有旧响应保护。

档案列表原有实体片数排除申请中/已取消；可用片判断仍仅AVAILABLE/REMAINING。没有实现独立的档案手工“出片数”字段，也没有增加申请数量汇总替代它。

## 查询与写入归属

业务规则只在FilmCopyLifecycleService维护，读DTO在独立Query；写模型在菲林片、申请单、档案拆分、履历各Repository。锁定返回Copy/Request领域记录，不返回跨聚合拼接对象。状态枚举使用FilmLifecycleEnums和现有前端FilmCopyStatusEnum/BizRequestStatusEnum，未新增页面状态映射。

新查询为单表+批量IN：片主键、request_id、parent_copy_id、申请单主键以及维护履历(resource_type,resource_id,operate_time)索引；列表申请号按当前页requestId一次批量读取，不新增跨聚合JOIN。既有片列表的film_copy/film两表读模型JOIN沿用主键/film_id索引，不新增JOIN表。迁移中的离线聚合在SQL注释说明用途。

## 迁移与实际库回查

目标jjx_erp_db，执行前账本与目录最大434，取435。通过scripts/db-migrate.sh执行/记账/同名归档435_film_copy_lifecycle.sql，新增received_time DATETIME(3) NULL、content_snapshot JSON NULL，更新status注释；保留全部旧片身份与状态。

Owner手工备份jjx_erp_db_backup_20261203-2303.sql，7,328,330字节、160张表，不含hr_employee；SHA256=f5a0c8aebe1a563bfeb27f7fc84d9c9ee55e742c18c95ecde929378464879b40。agent未生成/删除备份或维护备份索引；用户备份操作产生的backups目录改动未带入本卡提交。

实际回查：原copy_id=1、FC-2612-0001、request_id=1仍AVAILABLE，创建时间2026-12-03 22:22:06.895保持；旧received_time/content_snapshot为NULL，没有补造未知数据。原待回BR-2612-0002（request_id=2、申请1张）补copy_id=2、FC-MIG435-2-1、REQUESTED，新增LEGACY_REGISTER履历（维护ID18、批次migration435），时间2026-12-03 23:04:53.662。

历史待回没有原始内容快照，补登保留NULL并明确提示；仅在实际回片确认时按当时核对的档案补拍，origin=LEGACY_RECEIPT_CONFIRMATION，事件原因明确记录。旧实片无完整历史时页面显示缺口，不生成虚构过去事件。FC-MIG435为离线补登独立号段，日常新增仍走RedisSequenceService的FC序列。

ops.schema.version=435，applied包含435；ops.schema.file.435与归档SHA256一致：1665818b3de9bdbc50814a5f77cea66a934040c5d3d64013c157722d6791880e。DDL/补登正常完成，未创建新的正式表。

## 验证与边界

JDK21，隔离POM/构建目录.tmp/film-life-*，Maven堆1536MiB、测试JVM768MiB。后端56例：生命周期真实MySQL临时表13、独立H2并发3、工程绑定6、停用辅助6、停用真实临时表12、档案样式选择4、删除8、链读服务4，均无失败/跳过。临时表遮蔽正式表，不改正式业务数据；单叶树遍历用固定夹具避免MySQL临时表递归重复引用限制，其余生命周期SQL、锁与事务实际执行。H2竞争验证同请求只提交一次、不同请求不能重复回片、取消与回片不能同时成功，不宣称正式库并发压测。

验证覆盖：申请3片、回2片/取消1片、全部取消、同号重试/异体冲突、审计失败整单回滚、跨申请/跨档案/版本错误、申请中不可用/不可拆/不可销毁、冻结内容不随后改、历史补登确认补拍、封存销毁不改回片事实、母子拆片及禁止重复分配。

前端24例：新生命周期10、停用弹窗11、样式启停3；Windows Job Object整树1GiB、单worker、120秒，真实组件+模拟接口。覆盖固定ID/版本回片、未勾选拦截、列表状态按钮、原因/重试号、时间线母子跳转、历史缺口提示与旧响应保护。vue-tsc --noEmit及vite build（隔离.tmp/film-life-dist）退出0。状态枚举检查新增0，docs/迁移collation等结果以本次收尾命令输出为准。

迁移后表基线仍红：现有8张退役旧表print_artwork、print_artwork_version、print_film、print_film_copy、print_film_copy_pattern、print_film_pattern、print_film_request、print_style仍在目标库，不在现行批准/清理清单。未擅自删表、放宽基线或改清理脚本。

运行态正式出片/回片、页面实点与独立验收未执行；Owner需要更新前后端后验证，更新前不要继续使用旧版回片入口（旧实现会新建片记录）。本轮未启停服务。status=2仅代表待审核。

## 源文件清单

实现16个源文件，测试3个；另迁移435和本任务文档。下方仅列本卡源文件，不含用户备份WIP。

- `jjx-server/src/main/java/com/jjx/engineering/printing/film/FilmCommands.java`
- `jjx-server/src/main/java/com/jjx/engineering/printing/film/FilmCopyLifecycleController.java`
- `jjx-server/src/main/java/com/jjx/engineering/printing/film/FilmCopyLifecycleQuery.java`
- `jjx-server/src/main/java/com/jjx/engineering/printing/film/FilmCopyLifecycleRepository.java`
- `jjx-server/src/main/java/com/jjx/engineering/printing/film/FilmCopyLifecycleService.java`
- `jjx-server/src/main/java/com/jjx/engineering/printing/film/FilmLifecycleEnums.java`
- `jjx-server/src/main/java/com/jjx/engineering/printing/film/FilmQuery.java`
- `jjx-server/src/main/java/com/jjx/engineering/printing/film/FilmRequestRepository.java`
- `jjx-server/src/main/java/com/jjx/engineering/printing/film/FilmService.java`
- `jjx-server/src/main/java/com/jjx/engineering/printing/film/FilmSplitRepository.java`
- `jjx-server/src/main/java/com/jjx/engineering/printing/film/MaintenanceAuditRepository.java`
- `jjx-server/src/test/java/com/jjx/engineering/printing/film/FilmCopyLifecycleConcurrencyTest.java`
- `jjx-server/src/test/java/com/jjx/engineering/printing/film/FilmCopyLifecycleTransactionTest.java`
- `jjx-web/src/api/product/film.ts`
- `jjx-web/src/components/printing/__tests__/filmCopyLifecycle.spec.ts`
- `jjx-web/src/components/printing/FilmCopyTimeline.vue`
- `jjx-web/src/enums/product/film.ts`
- `jjx-web/src/views/product/film/model/copies/index.vue`
- `jjx-web/src/views/product/film/model/films/index.vue`
