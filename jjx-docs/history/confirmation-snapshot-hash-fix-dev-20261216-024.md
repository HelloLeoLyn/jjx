# 确认书快照哈希校验失败修复（dev-20261216-024）

日期：2026-12-16
状态：已实施并完成迁移（本地提交，push 由用户执行）

## 根因

`sales_order_confirmation_document.snapshot_json` 为 MySQL JSON 列。`OrderConfirmationDocumentService` 在
生成/发送时写入 `snapshot.toString()` 并保存原始字符串的 SHA-256；MySQL JSON 列会规范化字段顺序/空白，
`readVersion()` 读取后对规范化文本重算 SHA-256，与保存值必不一致，抛“确认书版本校验失败”。`send()` 处于
同一事务，校验失败即回滚，表现为每次发送都失败。`CustomerReceiptService` 回签校验走同一
`OrderConfirmationDocumentQuery.version()` 与哈希口径，也受同一根因影响。

## 方案

1）迁移 531 将 `snapshot_json` 从 JSON 改为 LONGTEXT（`utf8mb4_unicode_ci`），原样保存 JSON 字符串，后续
   `sha256` 始终按列中文本计算；不改 `sent_time`/`sent_by`、确认图/确认结论/客户回签规则。
2）历史行：JSON 列已丢弃原始字符串，无法还原原始哈希；迁移明确按当前列中规范化文本重算
   `sha256 = SHA2(snapshot_json, 256)`，仅更新不一致行并输出重算行数，不静默损坏。执行前核对
   `sales_order_confirmation_document` 当前 0 行，本次重算行数为 0；如他库存在历史行，迁移输出行数即为留痕。
3）后端：`OrderConfirmationDocumentQuery.latestSent` 带出快照原文；`OrderConfirmationDocumentService.send()`
   幂等判断改为按 JSON 语义比对最新已发送快照，避免历史规范化文本因字段顺序不同被误判为内容变化；
   `readVersion()` 仍按列文本校验 sha256；Repository/Query 注释明确 LONGTEXT 原样存储口径。
4）新增 `OrderConfirmationDocumentMysqlTest`：真实 MySQL 连接内临时表验证发送→读取哈希一致、重复发送幂等、
   内容变化后旧版本可读，以及 JSON 列历史行经迁移口径重算后哈希一致且可读、历史已发送版本迁移后仍幂等。

## 迁移与备份

- 编号：核对时 `ops.schema.applied` 最大 529、migrations 目录最大 530（530 为其他任务待执行文件），顺延取 531。
- 执行：`bash scripts/db-migrate.sh 531_confirmation_document_snapshot_text.sql --yes --task dev-20261216-024 --backup jjx-docs/sql/backups/jjx_erp_db_backup_20261216-1143.sql`
- 备份：使用已有用户手工全库备份 `jjx_erp_db_backup_20261216-1143.sql`（6197886B / 174 张表 / SHA256
  `300794d4177915f0710452c88de15cd7dbf016012aa7dd566a1a60eeb100f8f7`，已排除 `hr_employee`）；按仓库规矩
  脚本不自动生成备份。
- 执行输出：`legacy_rows_before_hash_update=0`、`legacy_sha256_recomputed=0`、`confirmation_document_rows=0`；
  已记账 `ops.schema.file.531` / `ops.schema.version=531`，并归档
  `jjx-docs/sql/migrations/applied/531_confirmation_document_snapshot_text.sql`。
- 表结构核对：`snapshot_json longtext CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL`。

## 验证

- 真实 MySQL 连接内临时表 + 定向 mvn（Java 21）：
  `JJX_CONFIRMATION_DOCUMENT_MYSQL=1 JJX_ORDER_CONFIRMATION_MYSQL=1 mvn -o test -Dtest=OrderConfirmationDocumentServiceTest,OrderConfirmationDocumentMysqlTest,OrderConfirmationServiceTest,CustomerReceiptServiceTest,OrderConfirmationImageServiceTest,SignedConfirmationPublishGuardTest`
  → Tests run: 50, Failures: 0, Errors: 0, Skipped: 1。其中新增 MySQL 用例 3 项全过；
  `OrderConfirmationServiceTest`（含 dev-20261216-020 相关用例）22 项通过、1 项 H2 专用并发用例跳过。
- `OrderConfirmationDocumentServiceTest`（H2）7 项全过，原有发送/幂等/冻结快照用例保持。
- `mvn -o compile`（Java 21）通过；`npm run check:docs`、`node scripts/check-migration-collation.mjs`、`bash scripts/check-model-baseline.sh`、`bash scripts/check-collation.sh --strict` 均退出 0。
- 未启停服务、未 push；运行态/浏览器未验证。表结构变更即时生效（旧服务代码在此结构下读取哈希已一致），
  新增 Java 幂等判断需重启进程后加载；当前历史数据 0 行。
