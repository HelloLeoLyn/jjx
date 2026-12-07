# 菲林版本改造基础：每产品一主档与版本样式模型

任务码：dev-20261207-003；2026-12-07；执行者 Codex（起草）→ DSH（接手补测、修缺陷、提交）；用户口径「你来接手」。

## 模型

1）`film_master`：每产品唯一菲林主档，`UNIQUE(product_id)` + 外键指向 `product`；`revision` 只做乐观锁，不承载业务版本号。
2）`film_version`：主档下的不可变版本，`version_no` 每主档从 1 递增（`UNIQUE(master_id,version_no)`），`content_snapshot` 存发布时的完整样式内容。
3）`active_master_id` 为生成列（`status='PUBLISHED'` 时取 `master_id`，否则 NULL）+ `UNIQUE`，由数据库保证「一个主档最多一个已发布版本」。
4）`legacy_film_id` 是历史档案的一次性导入身份，唯一且只用于迁移回填，实时业务不读它。
5）状态只有 `DRAFT / PUBLISHED / SUPERSEDED`，用 `CHECK` 约束；`FilmVersionModels.Status` 与库内约束同值。

## 迁移 455 的回填口径

1）只给「样式全部归属同一产品」的旧档案建主档；跨产品、无样式、样式无产品归属的档案一律不猜产品，不建主档。
2）旧档案按 `film_id` 升序成为该主档的草稿版本；同一主档有多份旧档案时全部保留为 `DRAFT`，不选「最新」自动发布。
3）只有「主档下仅一份档案 + 档案启用 + 样式全部启用 + 样式图与设计图附件有效」时才自动发布，其余留草稿待人工确认。
4）不修改 `film`、`style`、`film_style_rel`、`film_copy*` 任何行；重复执行不会重复导入（`legacy_film_id` 幂等）。

## 接口契约

1）`POST /engineering/printing/products/{productId}/film-master`：建主档，幂等返回既有主档。
2）`GET .../film-master/versions?pageNum&pageSize`、`GET .../versions/{versionId}`：列表与详情（详情返回 `content` 快照）。
3）`POST .../versions`（新建草稿）、`PUT .../versions/{versionId}`（改草稿）、`POST .../versions/{versionId}/publish`（发布）。
4）权限沿用 `engineering:film:view` / `engineering:film:edit`。

## 关键规则

1）版本内容只认后端：样式必须属于当前产品、必须已启用、样式图与设计图附件必须 `BOUND` 且归属一致，样式 1–100 个、不可重复。
2）`revision` 语义分离：新建草稿比对**主档** revision（主档行锁内取版本号）；改草稿、发布比对**版本** revision；不匹配返回 409「已变化，请刷新」。
3）已发布与历史版本不可改，改内容只能新建版本；发布前用当前库内容重算快照并要求与草稿一致，不一致报「样式或设计资料已变化，请重新保存后发布」。
4）发布先把其他版本置 `SUPERSEDED` 再把目标置 `PUBLISHED`，全程锁主档行。
5）`freezeCurrent(productId,styleIds)` / `freezeVersion(productId,versionId,styleIds)` 为下游 004/005 的冻结协议：`@Transactional(MANDATORY)`，只取指定样式，带上 `model=FILM_VERSION`、`masterId`、`versionId`、`versionNo` 身份，历史版本按显式 versionId 冻结、绝不追最新。
6）冻结快照被 `AttachmentAccessService` 视为附件硬引用：原样式图/设计图即使解除原素材关系，也不能删除。

## 本次发现并修复的缺陷

发布时的内容比对原用 `JsonNode.equals` 直接比较：草稿快照取自 JDBC 回值（`LongNode`），库内 JSON 列回读为 `IntNode`，两者恒不相等，导致任何版本都无法发布（`FilmVersionServiceTest` 4 项用例暴露）。改为 `FilmVersionSnapshot.same()`：先把新算内容按文本重新解析再比对数值节点类型，语义不变、比较正确。

## 测试

1）`FilmVersionServiceTest`（11 项，连接内临时表遮蔽正式表，不写业务行）：主档唯一与未知产品拒绝、快照内容与样式顺序、跨产品/重复/未启用/缺图拒绝、主档 revision 过期拒绝、草稿修改与发布后不可改、每主档唯一已发布、发布前内容变化拦截、当前版本冻结只取所选样式、历史版本冻结不追最新、未发布不可冻结、列表/详情与附件硬引用。
2）`FilmVersionMysqlTest`（8 项，随机隔离 schema 执行真实迁移 455 两次）：只给唯一产品档案建主档、旧档案各导入一次且状态按规则判定、快照保留旧样式内容、重复执行不改旧表、每主档唯一已发布与状态 CHECK、迁移后版本可冻结且身份稳定、草稿不可冻结、附件引用保护。

## 验证

1）`mvn -o -DskipTests compile`：BUILD SUCCESS。
2）`mvn -o test -Dtest='FilmVersionServiceTest,FilmVersionMysqlTest'`：19 项全过（11 + 8）。
3）`node scripts/check-docs.mjs`：通过（本文件带 BOM 并登记 INDEX）。
4）迁移 455 于 2026-12-07 16:45 经 `scripts/db-migrate.sh` 执行、记账并归档（备份 `jjx-docs/sql/backups/jjx_erp_db_backup_20261207-1456.sql`，SHA256 7551bf08…）：库内 `film_master` 1 行（产品 1）、`film_version` 1 行（v1 `PUBLISHED`、3 个样式、来源档案 PF-2612-001）；`film`/`style`/`film_style_rel` 未变；建表闸与表数基线复核通过。未启停服务。

## 遗留

1）453/454 仍未执行（属其他任务卡），455 已应用并归档；后续卡按已应用 455 的表结构开发，不要再重复执行 455。
2）前端版本维护页不在本卡范围（本卡只交付后端能力与 API）；004 路线卡、005 实物卡按 `versionId` 接入 `freezeVersion`，006 做收口验收。
3）旧档案「多档案 → 全草稿」的产品需人工选定发布版本，无自动挑版本逻辑。
