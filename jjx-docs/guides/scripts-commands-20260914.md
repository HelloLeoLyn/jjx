# 脚本命令手册（唯一入口）

状态：✅已实施
任务：dev-20260914-005
被取代 / 取代：无
什么情况看这篇：要跑仓库里的脚本（迁移/备份/导出/清理/自检）时，先看这一页
最后复核：2026-10-13
（2026-10-07 复核：备份口径同步为 CONVENTIONS §2 2026-09-28 版——脚本不再自动备份，改为校验手工备份存在；见 §2/§4/§6）

> 规则：**新增或修改 `scripts/` 下的脚本，必须同步更新这一页。**（规范见 `standards/CONVENTIONS.md`）
> 危险等级：🟢 只读（随时可跑） / 🟡 写文件或本地配置（可回退） / 🔴 改数据库（必须走"备份 → 人工确认 → 执行"）

## 0. 常用速查

| 我要干嘛 | 命令 | 等级 |
|---|---|---|
| 开工先自检 | `bash scripts/agent-preflight.sh` | 🟢 |
| 看库迁移版本差多少 | `bash scripts/db-migrate.sh --status` | 🟢 |
| 看初始化快照还新不新 | `bash scripts/db-export-init-subset.sh --verify` | 🟢 |
| 清理前先看会删什么 | `bash scripts/db-clean-test-data.sh` | 🟢 |
| 装 git 闸门（每 clone 一次） | `bash scripts/install-hooks.sh` | 🟡 |
| 重出初始化数据子集 | `bash scripts/db-export-init-subset.sh --task dev-YYYYMMDD-NNN` | 🟡 |
| 立刻拍一份全库快照 | `bash scripts/db-backup.sh --tag before-xxx --task dev-YYYYMMDD-NNN` | 🟡 |
| 看全库备份会落哪/会清谁 | `bash scripts/db-backup.sh --dry-run` | 🟢 |
| 执行一个迁移 | `bash scripts/db-migrate.sh <NN_x.sql> --yes --task dev-YYYYMMDD-NNN --backup <备份.sql>` | 🔴 |
| 批量补齐待执行迁移 | `bash scripts/db-migrate.sh --all --yes --task dev-YYYYMMDD-NNN --backup <备份.sql>` | 🔴 |
| 补记账/归档（不重跑） | `bash scripts/db-migrate.sh --record <NN> --yes --task dev-YYYYMMDD-NNN` | 🟡 |
| 迁移工具回归测试 | `python3 scripts/test-db-migrate.py` | 🟢 |
| 阶段收尾自查（迁移+新表） | `bash scripts/wrapup-check.sh` | 🟢 |
| 清理测试数据 | `bash scripts/db-clean-test-data.sh --execute` | 🔴 |
| 初始化数据（清业务数据，保留三组基线） | `bash scripts/db-init-data.sh` | 🟢 |
| 库存三本账对账 | `bash scripts/check-stock-summary.sh` | 🟢 |
| 入库单/检验批+数量守恒巡检 | `bash scripts/check-inbound-lot-integrity.sh` | 🟢 |
| IQC/质量处置跨表对账 | `bash scripts/check-quality-ledger.sh` | 🟢 |
| 业务单号规则巡检 | `bash scripts/check-doc-no.sh` | 🟢 |
| 库位标准巡检 | `bash scripts/check-location-standard.sh` | 🟢 |
| 改完代码/文档自查 | `cd jjx-web && npm run validate` | 🟢 |

---

## 0b. start-jjx.sh —— 启动后端（dev-20261018-029）

- 用途：Windows Git Bash / Linux 共用启动入口，默认按脚本位置定位 `jjx-server/target/jjx-server-1.0.0.jar`，从其他目录调用也可定位。
- 危险等级：🟡 启动后端进程（应用可能写日志、连接数据库）；`--help` 为 🟢 只读。执行前须有当次明确的服务启动授权。
- 前置：Bash、Java、已构建的后端 JAR。查看帮助：`bash start-jjx.sh --help`；启动：`bash start-jjx.sh`。
- 配置：默认尝试 `/etc/jjx-server/jjx.env`，不存在时使用当前环境变量继续启动；不使用 AI 时无需配置 AI。该默认文件存在但不可读时仍报错。
- 自定义配置文件：`JJX_ENV_FILE='/c/private/jjx.env' bash start-jjx.sh`。文件按 Bash 语法加载并导出变量；显式指定后文件必须存在且可读，空路径也会报错。请只加载可信文件，不把密钥提交到仓库。
- 自定义 JAR：`JJX_JAR_FILE='/c/build output/jjx-server.jar' bash start-jjx.sh`。覆盖路径中的空格须加引号，相对覆盖路径以当前工作目录为基准。
- AI 环境变量：`JJX_ARCHIVE_AI_URL`、`JJX_ARCHIVE_AI_API_KEY`、`JJX_ARCHIVE_AI_MODEL`、`JJX_ARCHIVE_AI_PROXY`；也可直接由调用环境提供。未配置 AI 时，AI 识别功能仍按业务接口提示配置。
- 退出码：帮助为 `0`，参数或文件检查失败为 `1`；通过检查后以 `exec java -jar` 运行，退出码由 Java 进程决定。

## 1. scripts/agent-preflight.sh —— 开工自检

- 用途：动手前一条命令看全局——git 闸门是否装、库迁移版本是否与代码一致、只读账号是否可用、文档门禁过不过、工作区有没有别人的 WIP。
- 危险等级：🟢 只读（不写库、不写文件；只调用 `db-migrate.sh --status` 与 `node scripts/check-docs.mjs`）。
- 前置：在仓库内执行；数据库可连（连不上会标 ✘，但不会改任何东西）。
- 命令：`bash scripts/agent-preflight.sh`
- 输出怎么读：5 段逐项 ✓ / ⚠ / ✘ —— **✘＝阻塞项（挡开工）**，**⚠＝提醒项（不挡开工）**；结尾会写清是"自检通过"还是"未通过"，通不过就先处理标 ✘ 的项。
- 退出码：`0`=无阻塞项（可能带 ⚠ 提醒）；`1`=有阻塞项 ✘。
- 两类常见 ⚠：① 工作区有未提交改动（只是提醒你提交时别混别人的 WIP）② `jjx_ro` 不可用（只影响 commit-msg 的任务码真实性校验）。
- 备注（2026-09-14 修复，任务 dev-20260914-012）：曾误报「库中未记录已应用版本」——原因是抓的字段名和 `db-migrate.sh --status` 实际输出（`已应用: 66,67,…`）对不上；现已按"取集合最大值 vs 目录最大号"比较，"首次登记前"才提示未记录，且只算 ⚠。

## 2. scripts/db-migrate.sh —— 迁移唯一执行通道（预览 → 备份校验 → 逐条执行/记账 → 同名归档）

- 用途：迁移的**唯一**入口。默认只预览；执行时按已应用集合补齐待办，**逐条执行、记账回查成功后把文件移入 `jjx-docs/sql/migrations/applied/`**。
- 危险等级：🟢 默认/`--status`（只读）／🔴 `--all`/单文件/`--retry`（执行 SQL）／🟡 `--record`（补记账+归档）。
- 前置：迁移文件放 `jjx-docs/sql/migrations/`（`NN_<描述>.sql`，含 `applied/`）；**已有手工全库备份**（默认仓库内 `jjx-docs/sql/backups/`，或 `--backup`/`JJX_MIGRATE_BACKUP` 指定）——2026-09-28 起脚本**不再自动备份**，只校验手工备份存在才放行；备份必须排除 `hr_employee`。写操作必须带真实任务码；需要 `bash`/`python3`/`mysql`/`flock`。
- 命令：
  - 查待执行/待归档：`bash scripts/db-migrate.sh --status`
  - 批量执行待办：`bash scripts/db-migrate.sh --all --yes --task dev-YYYYMMDD-NNN --backup <备份.sql>`
  - 执行单个：`bash scripts/db-migrate.sh <NN_x.sql> --yes --task dev-... --backup <备份.sql>`
  - 人工核实已生效后补记账/归档（不重跑 SQL）：`bash scripts/db-migrate.sh --record <NN> --yes --task dev-...`
  - 失败/中断后显式重试：`bash scripts/db-migrate.sh --retry <NN> --yes --task dev-... --backup <备份.sql>`
- 输出怎么读：先列「待执行 / 已记账待归档 / 恢复记录」，再逐条执行；结尾「执行摘要」给成功 / 已记账未重跑 / 失败待恢复 / 未执行。
- 退出码：0=成功，非 0=中止（**失败即停，SQL 可能部分生效，不自动回滚**）。
- 注意：**不要直接 `mysql < 文件`**；失败/中断禁止自动重跑——用 `--record`（已生效）或 `--retry`（确需重试）。断点记录在仓库 `.tmp/db-migrate/`（按目标库隔离），未恢复前别清。
- Windows / Git Bash（dev-20261119-004）：原生 Python 输出的盘符路径经 cygpath 转为 shell 路径；恢复记录仍先 fsync 文件后原子替换，Windows 跳过不支持的目录 fsync。

## 2b. scripts/test-db-migrate.py —— 迁移工具隔离回归（2026-10-11，任务 dev-20261011-014）

- 用途：`db-migrate.sh` + `pre-commit` 归档闸门的隔离回归（**不连库、不执行正式 SQL、不启服务**；用 mock mysql + 临时目录）。
- 危险等级：🟢 只写临时目录。
- 前置：`python3`/`bash`/`git`/`flock`。
- 命令：`python3 scripts/test-db-migrate.py`（20 条用例，覆盖预览无副作用、按号排序且补低号遗漏、SQL/记账/读取失败即停、只补归档续跑、另一库扫归档、重复号拒绝、备份/任务校验、缺账本不从最大号推断、连接/账本异常 fail-closed、指纹变更拒绝、同库锁、归档门禁同名放行/改内容拒绝）。
- 退出码：0=全通过，非 0=有用例失败。

## 2c. scripts/wrapup-check.sh —— 收尾自查（迁移 + 新表治理）（2026-10-11，任务 dev-20261011-018）

- 用途：阶段收尾时跑一次，确认「有没有管」：① 迁移台账对平（待执行 0 / 待归档 0）；② 新表清理归属（覆盖率无「无归宿」）；③ 建表闸（无未批准新表）。
- 危险等级：🟢 只读（只调用 `db-migrate.sh --status`、`db-clean-test-data.sh` 只读体检、`check-model-baseline.sh`）。
- 前置：仓库内执行；数据库可连。
- 命令：`bash scripts/wrapup-check.sh`
- 退出码：0=无缺口；1=有缺口（逐项处理后重跑）。不常开进 `validate`（开发中途会因待记账/待归档一直红）。

## 3. scripts/db-export-init-subset.sh —— 初始化数据子集（滚动重出）

- 用途：按清单导出"进入初始化脚本的正式数据子集"快照（给新环境开账用，**不是全库备份**）；也可只读校验最新快照是否还与新库一致。
- 危险等级：🟡 只读库 + 写仓库文件（产出新快照，可回退）／`--verify` 为 🟢 纯只读。
- 前置：清单 `jjx-docs/sql/init/init-subset-tables.txt` 存在且其中的表都在库里（有已下线的表会直接中止）；`--task` 必须是真实任务码。
- 命令：
  - 重出：`bash scripts/db-export-init-subset.sh --task dev-YYYYMMDD-NNN`
  - 只体检：加 `--dry-run`（打印逐表行数，不落文件）
  - 只读校验：`bash scripts/db-export-init-subset.sh --verify`（✓最新 / ⚠行数有差异 / ✘缺表或表集合不一致）
- 输出怎么读：逐表行数 + 合计 → 文件路径/字节数/md5/表数/总行数 → 列出旧份（**不自动删**，删旧份要人工确认后单独做）。
- 退出码：0=成功或快照一致，1=失败或有差异。
- 注意：产出会进 git（属 CONVENTIONS §2 例外备案），git 里**只留最新一份**。

## 4. scripts/db-clean-test-data.sh —— 清理测试数据入口

dev-20261213-006：新增油墨位置迁移501后，位置扩展`ink_location`、旧文本映射`ink_location_legacy`随库位主档保留；`ink_location_move`随批次清空。危险等级、执行授权及手工备份前置不变；本卡未执行迁移或清库。

印刷资源自 dev-20261128-009 起按用户新要求纳入**全量清理**，覆盖 dev-20261127-002 的保留口径：`print_artwork`、`print_artwork_version`（含样式）、`print_film_copy`、`print_film_request`、`engineering_screen_frame`、`print_frame_stretch`、`engineering_screen_plate`（含多菲林来源与排布）及维护/发布/幂等履历。v29（2026-12-01）补齐 dev-20261201-004/005/006 的 5 张新表：`print_style`、`print_film`、`print_film_pattern`、`print_film_copy_pattern`、`engineering_screen_plate_pattern`；关系表先于主档，`print_film` 在 `print_film_copy` 之后。先清用版、网版，再清来源实体/申请/版本/主档、绷网/网框，执行后核验归零。印刷版本附件引用随之删除；图纸附件纳入业务附件清理，仍被保留来源共用的有效附件继续保护。刀模、库位、生产设备、门户语言配置等其他基础资料保留；`--domains purchase/inventory/quality` 不清印刷资源。本次只更新脚本，未执行真实清库。

- 回归：`python3 scripts/tests/test_clean_products.py`（🟡 仅临时夹具；需支持 forkpty 的 Python 3 和 bash，`--help` 可查看用法）。MySQL 固定替换为模拟客户端，另设无效地址及口令防止误连，覆盖印刷清理顺序、共享附件、域边界及备份/终端守卫。
- 用途：`jjx-docs/sql/00_clean_test_data.sql`（整表 TRUNCATE + 条件 DELETE，表清单以脚本实际解析为准）的**唯一**入口。
- 危险等级：🟢 无参数/`--domains`=只读体检（不写库）／🔴 `--execute` 真清理（固定顺序：体检 → 校验手工备份 → 人工确认 → 执行）。
- 前置：`--execute` 必须**在终端手工执行**（agent/管道一律拒绝）；确认方式=手工输入库名 `jjx_erp_db`；**已有今天的全库备份**（默认 `JJX_BACKUP_DIR`＝仓库内 `jjx-docs/sql/backups/`，或 `--backup`/`JJX_CLEAN_BACKUP` 指定）——2026-09-28 起脚本**不再自动备份**、只校验手工备份存在才放行；备份必须排除 `hr_employee`。
- 域参数：`--domains <逗号分隔>`，可选 `purchase` / `inventory` / `quality`，可组合；域模式跳过 `sys_task` 清理。
- 物料归类配置：`inventory_material_classify_rule`（迁移 308 的关键词归类规则）列入保留白名单，随物料分类保留，全量及域清理均不删除。
- 基础资料保留（2026-11-25，dev-20261125-005）：`inventory_storage_location`（库位）、`production_equipment`（生产设备）、`portal_language_config`（门户语言配置）在全量及所有域模式都保留。预览展示三表保留行数，执行后校验行数与执行前一致；不一致返回非零，不能视为清理成功。此校验只证明行数未变化，不等于逐字段内容校验。
- 产品口径（2026-10-13 起）：全量清理**一律包含产品资料**（`product_config_option`、`product_config_model`、`product`、`product_category`，随后清理无业务引用的 PRODUCT 库存身份，MATERIAL 身份保留），不再需要单独参数或单独执行；`--include-products` 保留兼容、等价默认，`--domains` 域模式下忽略（域模式不含产品）。清产品不能区分正式与测试产品。
- 产品关联保护：预览及人工确认后检查保留表的 `product_id` / `product_code` 和产品相关标签关系；附件引用排除实际清理计划中按来源整组删除的引用，避免作业规范等已安排删除的引用误阻断。刀模引用图、刀模附件关联行保留，仅在全量清产品时解除 `engineering_die` 来源引用上的旧产品 ID/编码（不按图纸类型豁免其他来源）；解除后存在有效引用唯一键冲突即中止，不合并或删除刀模引用。其他保留来源存在产品引用（含悬空引用）继续中止。关联业务表先清，产品资料后清；查询失败即中止并显示错误。执行后核验四张产品表及 PRODUCT 库存身份为零、刀模附件旧产品关联为零，日志记录 `include_products` / `domains`；域模式不解除刀模附件产品关联。（dev-20261204-017）
- 刀模附件隔离回归：`python3 scripts/tests/test_clean_die_attachments.py -v`（🟡 仅写临时 SQLite 夹具，不连接业务库、不清理真实数据；前置 Python 3、bash；`--help` 查看测试参数）。覆盖已计划删除引用、刀模共用图片保留、旧产品关联解除、唯一键冲突阻断、查询失败和域模式保留。
- 命令：
  - 体检（全量含产品）：`bash scripts/db-clean-test-data.sh`
  - 只体检三域：`bash scripts/db-clean-test-data.sh --domains purchase,inventory,quality`
  - 真清（含全部产品）：`bash scripts/db-clean-test-data.sh --execute`（用今天的全库备份；无备份即中止；须终端手输库名）
  - 真清三域：`bash scripts/db-clean-test-data.sh --domains purchase,inventory,quality --execute`（仍须终端手输库名）
  - 指定备份：`bash scripts/db-clean-test-data.sh --execute --backup <手工全库备份.sql>`
- 输出怎么读：① TRUNCATE 组（有数据的表逐条列出行数 + 合计）② DELETE 组（将删/保留条数）③ **覆盖率校验**（库表是否都有归宿：清理清单 ∪ 保留白名单；有未登记的表即**阻断清理**，提示是加进清理段还是补进保留清单/`RETAINED_TABLES`）→ `--execute` 时先**校验手工备份存在**并打印备份路径/md5 → 执行后在 `$JJX_BACKUP_DIR/clean-test-data-log.txt` 留痕（脚本会清空 `sys_oper_log`，库里留不下痕迹）。
- 退出码：0=体检通过或清理成功，1=拒绝执行/中止/失败。

## 4b. scripts/db-init-data.sh —— 初始化数据（清业务数据 + 可选种子）（2026-12-13，任务 dev-20261213-027）

- 用途：`jjx-docs/sql/00_init_data.sql` 的**唯一**入口——把库从开发/测试态重置为可交付初始态：按用户确认的清单（2026-12-13 初版 + 2026-12-15 B 组追加）清掉 57 张表的业务/测试数据（另 3 张条件清理：`sys_attachment_ref` 按来源清、`engineering_resource_product_rel` 只删非 DIE、`sys_attachment` 只删无引用孤儿）；**7 仓、附件类型、属性模板+品类必填矩阵三组运行基线保留原样**，只在显式 `--with-seed` 时按 `jjx-docs/sql/seed/00_init_seed.sql` 幂等 upsert 补缺（换环境/重装用，默认不跑）。
- 危险等级：🟢 无参数＝只读预览（不写库）／🔴 `--execute` 真清理（固定顺序：预览 → 校验手工备份 → 人工确认 → 执行 → 核验）。
- 前置：`--execute` 必须**在终端手工执行**（agent/管道一律拒绝）；确认方式=手工输入目标库名；**已有今天的全库备份**（默认 `JJX_BACKUP_DIR`＝仓库内 `jjx-docs/sql/backups/`，或用 `--backup`/`JJX_INIT_BACKUP` 指定；下限 100KB / 50 张表，低于下限视为不是全库备份）——2026-09-28 起脚本不自动备份、只校验手工备份存在才放行，备份必须排除 `hr_employee`。库必须先跑完全部迁移（清理/基线表缺一即中止，本脚本不动表结构）。
- 清理范围（57 张整表 + 3 张条件，先子后父）：产品资料（`product_work_spec_item` / `product_work_spec_version` / `product_config_option` / `product_config_model` / `product` / `product_category`）、库存（`inventory_item` / `inventory_material`）、仓储工装（`engineering_die_usage` / `engineering_die` / `production_equipment` / `ink_location` / `inventory_storage_location`）、标签（`sys_tag_rel` / `sys_tag`）、销售域（订单 `sales_order_confirmation_document` / `sales_order_customer_receipt` / `sales_order_confirmation` / `sales_order_stock_reserve` / `sales_order_product` / `sales_order`；评审报价 `review_flow` / `sales_quotation_flow` / `sales_quotation_item` / `sales_quotation` / `sales_inquiry`；发货收款发票退货 `sales_delivery_item` / `sales_delivery` / `sales_receipt` / `sales_invoice` / `sales_return_item` / `sales_return`；样品单 `sales_sample_bom` / `sales_sample_defect_record` / `sales_sample_process` / `sales_sample_requisition_sign` / `sales_sample_round` / `sales_sample_transfer` / `sales_sample_order`）、工程/BOM/工艺（`engineering_bom_item` / `engineering_bom` / `engineering_routing_item` / `engineering_routing` / `engineering_work_item_demand` / `engineering_work_item` / `engineering_standard_process_usage`）、油墨需求（`ink_demand_reservation` / `ink_demand_allocation` / `ink_demand_line` / `ink_demand`）、缺口预警（`order_shortage_ledger` / `inventory_alert_log`）、事件队列（`sys_event_outbox`）、运行时日志（`sys_login_log` / `sys_oper_log` / `sys_notification` / `sys_error_log`）；条件清理：`sys_attachment_ref` 按 `source_type` 清（`inquiry` / `quotation` / `sales_order` / `sample` / `sample_order` / `sales_delivery` / `sales_order_confirmation_document` / `order_confirmation_item` / `product` / `work_spec`，其余来源保留）、`engineering_resource_product_rel` 只删 `resource_type <> 'DIE'`（DIE 机种关联保留）、`sys_attachment` 只删清理后无引用的孤儿（且不被 `quality_template_registry.file_id` 引用；磁盘文件不删、保留来源不删）。
- 保留对照（执行前后行数必须一致）：三组运行基线（7 仓 / 附件类型+来源 / 属性模板+必填矩阵）＋菜单/角色/权限/字典/配置、客户档案（`sales_customer` / `sales_customer_address` / `sales_customer_contact`）、遗留表 `sales_order_review`、供应商、物料分类、质量模板、工程标准工序（`engineering_standard_process`）、HR 等 23 张保留表；另核验刀模机种关联 `engineering_resource_product_rel` 的 DIE 行数不变。
- 事务：清理 SQL 自己的 `START TRANSACTION` 保留、`COMMIT` 由脚本末尾补；`--with-seed` 时种子并入**同一事务**——任一句失败（含外键 1451）整轮回滚，不会停在"清了数据没种回基线"。清理 SQL 自带 guard：直接 `mysql < 00_init_data.sql` 因缺少会话变量 `@jjx_init_db_confirm` 会被 SIGNAL 45000 拒绝。附件删除守卫：`sys_attachment` 上有迁移 271 的 `trg_attachment_v1_no_delete`（物理删附件无条件拦截）；`--execute` 在执行前临时摘除、结束（成功或失败）按原样恢复，核验阶段再确认它已存在。
- 命令：
  - 预览（推荐先跑）：`bash scripts/db-init-data.sh`
  - 真执行：`bash scripts/db-init-data.sh --execute`（终端手输库名；用当天的全库备份）
  - 指定备份：`bash scripts/db-init-data.sh --execute --backup <手工全库备份.sql>`
  - 换环境补三组基线：`bash scripts/db-init-data.sh --execute --with-seed`
- 输出怎么读：① 清理清单逐表行数+合计（条件清理表单独打印将删/保留条数）→ ② 三组运行基线当前行数（标注"保留，不清理"）→ ③ 23 张保留表对照值 → ④ 刀模机种关联 DIE 行数（保留）→ `--execute` 时校验手工备份并打印路径/字节/表数/md5、临时摘除/恢复附件删除守卫触发器 → 执行后核验：清单表全 0、条件清理命中 0 条、三组基线行数不变（`--with-seed` 时为 ≥ 种子行数）、保留表行数不变、DIE 行数不变、附件类型树无 parent_id 断链。
- 退出码：0=预览通过或执行+核验通过，1=拒绝执行/中止/执行失败（整体回滚）/核验不通过。
- 种子：`jjx-docs/sql/seed/00_init_seed.sql` 由 mysqldump 从当前库导出后转成 `INSERT ... ON DUPLICATE KEY UPDATE`（幂等 upsert，**不删现有行**），文件头记录重出命令与转换规则；`sys_attachment_type` 按 parent_id 层级父行在前重排。

## 5. scripts/clean-archive-ocr-data.sh —— 清档案 OCR 测试数据（并行会话产出）

- 用途：只删历史档案 OCR 的测试档案及其草稿产物（范围很窄，1~2 条）。
- 危险等级：🔴 改数据库。**注意：本脚本用 `--yes` 放行，与上面"🔴 必须手输库名"的统一口径不一致**（待用户决定是否统一）。
- 前置：默认只预览；`--yes` 才备份并删除。
- 命令：`bash scripts/clean-archive-ocr-data.sh`（预览）／加 `--yes`（真删）。
- 退出码：0=成功，非 0=中止。

## 6. scripts/db-backup.sh —— 独立全库备份（2026-09-14 新增，任务 dev-20260914-027）

- 用途：不触发任何库内变更，只想**立刻拿一份全库快照**时用（补上此前只能手敲 `mysqldump` = 绕过规范入口的缺口）。
- 与其它脚本的边界：迁移/清测试数据脚本（§2/§4）**已不再内部自带备份**，都改为「校验手工备份存在才放行」（2026-09-28 口径）——本脚本仍是想立刻拿一份全库快照时的独立入口；`db-export-init-subset.sh` 出的是初始化交付物、**不是备份**。
- 危险等级：🟡 只读数据库 + 写备份文件（可回退）；`--dry-run` 为 🟢 纯预览（不落盘）。
- 前置：`mysqldump` 可用；数据库可达；`JJX_BACKUP_DIR`（2026-09-23 起默认**仓库内** `jjx-docs/sql/backups/`）可写。
- 默认排除：导出**默认带 `--ignore-table=jjx_erp_db.hr_employee`**（人事档案表含身份证密文/住址/电话；2026-09-23 用户口径：只排除它，其余都能入库）；要包含用 `JJX_BACKUP_EXCLUDE_DEFAULT=` 显式覆盖。
- 命令：
  - 例行：`bash scripts/db-backup.sh`
  - 带来源/任务码：`bash scripts/db-backup.sh --tag before-xxx --task dev-YYYYMMDD-NNN`
  - 只看不写：`bash scripts/db-backup.sh --dry-run`
  - 常用开关：`--reason <文案>`、`--out-dir <dir>`、`--keep-days <N>`（默认 14）、`--no-clean`、`--exclude-table <表名>`（可重复）
- `--exclude-table`（2026-09-14 加，任务 dev-20260914-028）：导出时跳过该表（内部转 `mysqldump --ignore-table`），如 `--exclude-table hr_employee`；**排除后的产物不是可完整恢复的全库备份**，只当剪裁快照用（脚本会打 ⚠ 提醒）。
- 输出怎么读：报告库/目录/文件名/原因/任务码/清理策略 → 备份后给 **字节数 / 表数 / md5** + 恢复命令 → 再走过期清理段。
- 产物：`jjx_erp_db_backup_YYYYMMDD-HHmm[_tag].sql`，同名冲突自动加 `-2/-3`，**不覆盖**；文件头 1~3 行=备份人/原因/任务码，并追加一行到 `<备份目录>/db-backup-log.txt` 留痕。
- 清理口径：只删 `<备份目录>` 下超过 `--keep-days`（默认 14 天）的 `jjx_erp_db_backup_*.sql`（= 全库备份）；guard 表级备份、`.tar.gz` 等**只提示不删**。
- 退出码：0=备份成功；1=前置不满足 / 备份失败 / 产物异常（<1KB 或 0 张表）。
- 注意：备份默认落**仓库内** `jjx-docs/sql/backups/` 并默认排除 `hr_employee`，**随任务提交推送**（CONVENTIONS §2，2026-09-23 恢复口径）；巨型历史 dump 仍按 §2 保留策略（每日只留最新 + 14 天）清理。

## 7. scripts/install-hooks.sh —— 安装 git 闸门

- 用途：把本仓库的 `pre-commit` + `commit-msg` 钩子挂上（`core.hooksPath=scripts/hooks`）。
- 危险等级：🟡 只写本地 git 配置，不碰数据库；可卸载。
- 前置：在仓库内执行；`scripts/hooks/*` 存在。
- 命令：`bash scripts/install-hooks.sh`；卸载：`git config --unset core.hooksPath`
- 输出怎么读：确认 `core.hooksPath = scripts/hooks` + 已启用钩子清单。
- 退出码：0=成功。

## 8. scripts/check-stock-summary.sh —— 库存三本账对账（2026-09-23 扩查，任务 dev-20260923-017）

- 干什么：只读对账，抓「库存三本账」不一致 —— ①汇总表 `inventory_stock` ≠ 批次明细合计；②有明细无汇总；③有汇总无明细；
  **④批次结存 `inventory_stock_item.quantity` ≠ 流水派生结存（`inventory_transaction` 按批次求和）；⑤有流水、无批次行（孤儿流水）**。
- 危险等级：🟢 只读（只跑 SELECT，不改库、不写文件）。
- 前置：mysql 可连（连不上只提示不阻塞）；库不可达时退出码 0。
- 命令：
  ```bash
  bash scripts/check-stock-summary.sh            # 咨询模式：只报告，永远 exit 0
  bash scripts/check-stock-summary.sh --strict   # 有不一致则 exit 1（已接进 npm run validate）
  ```
- 输出怎么读：看 5 个计数是否全为 0；第 ④ 类不一致 = 有代码绕过唯一入口 `InventoryStockMutationService.applyDelta`（或只改余额没写流水）；
  第 ⑤ 类 = 批次行被删/未建但流水已写。修复口径：按批次明细重算汇总，并补齐/冲销流水（参见 `CONVENTIONS` 库存口径铁律）。
- 退出码：0=一致或咨询模式；1=`--strict` 且有不一致。

## 9. scripts/check-inbound-lot-integrity.sh —— 入库单/检验批 + 数量守恒巡检（九查）

- 干什么（只读巡检，两类共八查）：
  **A. 单据/批次谱系三查**（任务 dev-20260923-010）：① 生产来源入库明细 `lot_id` 覆盖率；② 同一 lot 被多张未取消单据重复计账（明细合计 ≤ 批合格量）；③ 已过账明细 = 入库侧流水（按 `inventory_item_id + batch_no`）。
  **B. 数量守恒六查**（④~⑧ 为任务 dev-20260923-023；⑨ 为 dev-20260923-032，2026-09-23 新增）：④ 判定数量守恒（`pass+fail=inspected ≤ lot_quantity`）；⑤ 不良台账守恒（批 `fail` = Σ NCR 不良；未作废处置量 ≤ NCR 不良量）；⑥ 有效批合格量 ≤ 可判上限（批量 − 该批自身已报废未回收 − 让步未确认，与判定护栏 dev-20260923-021 同口径）；⑦ 工单完工 = 有效批合格累计（防"复检换代不重算"复发）；⑧ `stored_quantity ≤ pass_quantity`；**⑨ 有效 FQC 批（`pass>0` 且无后继版本）必须能查到挂在其 `lot_id` 上、未取消(`order_status<>9`)的生产入库明细**（兜住"该出的单没出"——含完工入库单 FI 序号定长导致静默不出单，看板 2250）。
- 危险等级：🟢 只读（只跑 SELECT）。
- 前置：mysql 可连（连不上只提示不阻塞）；可选 `JJX_LOTID_CHECK_SINCE=YYYY-MM-DD` 只巡检该时间后的入库单（存量基线用）。
- 命令：
  ```bash
  bash scripts/check-inbound-lot-integrity.sh            # 咨询模式：只报告，永远 exit 0
  bash scripts/check-inbound-lot-integrity.sh --strict   # 有不一致则 exit 1（已接进 npm run validate）
  ```
- 输出怎么读：九个计数必须全 0；任一 > 0 会列出明细行。
  ⑥ 的口径说明：按「有效批自身」聚合，不按整条批链 —— 本系统是"整批重判(差额)"模型，每个新版本都会重新声明整批不良，链级聚合会重复计入（实测同一物理 2 件在两次复检里各记一次）。
- 退出码：0=一致或咨询模式；1=`--strict` 且有不一致。

## 10. scripts/check-doc-no.sh —— 业务单号规则巡检（2026-09-23 接进门禁，任务 dev-20260923-030）

- 干什么（只读巡检，三项）：
  ① **规则键缺失**：`sys_config` 里 20 个业务域的 `biz_no_rule.<bizType>` 必须各恰好 1 条启用（缺失即列出）；
  ② **容量预警**：`sys_number_sequence` 的当前值 ≥ 该域配置位数的 80%（如 3 位 → ≥ 800）时列出，提示进位/扩容；
  ③ **时间戳式编号回归**：`jjx-server` 的 quality/inventory 域里出现 `yyyyMMddHHmmssSSS` 或 `CAPA.*currentTimeMillis` 即失败（单号必须走 `sys_number_sequence`）。
- 危险等级：🟢 只读（只跑 SELECT + grep）。
- 前置：mysql 可连、`rg`（ripgrep）存在（缺失会静默跳过第 ③ 项）；连不上库时按脚本退出码判定。
- 命令：
  ```bash
  bash scripts/check-doc-no.sh            # 直接当门禁：有不一致即 exit 1（无 --strict 参数）
  ```
- 输出怎么读：三项全部通过会打印 `Document number rule check passed.`；① 会逐行 `MISSING biz_no_rule.xxx`；② 会打印 `sequence_key/period_key/current_value/configured_digits` 表；③ 会打印命中的文件行。
- 退出码：0=通过；1=任一项不通过。
- ⚠️ 与单号方案（`design/doc-no-rules-dev-20260922-023.md`）联动：新增/改名业务域后，脚本里的 `required` 列表与 `sys_config` 必须同步，否则误报。

- `scripts/check-result-case.mjs`：检查 PASS/FAIL 结果比较是否统一且大小写安全；退出码 `0`=绿、`1`=红。

## 10b. scripts/task-register.sh —— 开发任务登记唯一入口（2026-09-24 立，任务 dev-20260924-032 同批）

- **用途**：登记 `dev-YYYYMMDD-NNN` 任务到 `sys_task`。**禁止再手写取号 SQL**（并行会话各自 `MAX+1` 必然撞号，且手写 SQL 出过两类事故：`LPAD(@base+n,3,'0')` 被当小数产出畸形码 `dev-YYYYMMDD-14.`；`INSERT…SELECT…FROM sys_task` 少聚合 → 插多行 → 整条回滚）。
- **危险等级**：🔴 改数据库（INSERT `sys_task`）+ 🟡 写备份文件/索引
- **用法**：`bash scripts/task-register.sh --title "标题" [--priority P2] [--desc-file <file>] [--by dahuang] [--dry-run]`
- **内部保证**：① 改库前 sys_task 表级 guard 备份（落 `jjx-docs/sql/backups/`）② 取号+插入用**单条聚合 SQL**（`CAST(... AS UNSIGNED)` 再 `LPAD`）③ 撞唯一约束**自动重试**（≤3 次）④ 登记后**回查** `task_code` 格式（`^dev-YYYYMMDD-NNN$`）与当日最大号，不符即报错 ⑤ 拿到真码后才写 `backup-index.tsv`
- **退出码**：0=成功（stdout 打印 `task_code`）；1=参数/前置/登记失败
- **注意**：撞号报错**不一定是别人抢先**——先看 SQL 是否插了多行；并发下以脚本回查结果为准（唯一约束是最后一道保险）

## 10c. scripts/check-model-baseline.sh —— 表数基线门禁（2026-09-28，任务 dev-20260928-020）

- **用途**：只读核对 `jjx_erp_db` 的实际表名清单、已批准新表和类型后缀白名单；`--write-baseline` 受控更新基线并先备份原文件。
- **危险等级**：🟢 无参数/`--baseline`=只读数据库检查；`--write-baseline` 仅写基线文件（可回退），不改数据库。
- **用法**：`bash scripts/check-model-baseline.sh`；`bash scripts/check-model-baseline.sh --write-baseline`；`bash scripts/check-model-baseline.sh --baseline <path>`；`bash scripts/check-model-baseline.sh --help`。
- **退出码**：`0`=通过；`1`=检查失败、参数错误或数据库/文件读取失败。
- **检查项**：①未批准新表（库有、基线+批准例外里没有）②批准例外在库（防登记后忘了建）③基线表都在（防静默删表）④类型后缀闸（`_scrap/_rework/_return/_release` + 可选 `_order/_item` 结尾，白名单外即红）⑤白名单质量（debt 必带 retireTask/target，false-positive 必带 reason）⑥**批准例外字段**（每条 `approvedNewTables` 必须带 任务码/日期/提案链接，§15.7）⑦同构表告警（仅提示）⑧**清理归属**（每张基础表必须在 `00_clean_test_data.sql` 的 TRUNCATE/DELETE 或 `db-clean-test-data.sh` 的 `RETAINED_TABLES` 里有归宿，漏登记即红；2026-12-01 立，起因 dev-20261201-004/005/006 新增印刷表未登记，清理体检的覆盖率校验直接中止）。
- **接线（2026-09-28 复核补正 dev-20260928-045）**：`npm run validate`（`check:model-baseline`）+ `scripts/hooks/pre-push`（红则拦）+ `db-migrate.sh` 执行后复核（仅提示不阻断）。

## 10d. scripts/check-location-standard.sh —— 非标库位巡检（2026-12-13，任务 dev-20261213-018）

- 干什么（只读巡检）：列出「名称不匹配标准名 `^[A-Z]区-(NN|00)架-(NN|00)层-(NN|00)格$`，或编码不匹配标准码 `^[RFSKDWM][A-Z]-R(NN|00)L(NN|00)B(NN|00)$`，且 `location_type<>'temp'`」的库位；`NN` 为两位数字，`00` 为缺段占位。
- 危险等级：🟢 只读（只跑 SELECT，不改库、不写文件）。
- 前置：mysql 可连 `jjx_erp_db`；`DB_HOST/DB_PORT/DB_USER/DB_PASS/DB_NAME` 可覆盖连接。
- 命令：`bash scripts/check-location-standard.sh`（默认，排除油墨仓）/ `--include-ink`（纳入油墨仓）/ `--help`。
- 输出怎么读：列出非标行（location_id/warehouse_code/location_code/location_name/issues），末行 `非标库位：N 行`；默认提示被排除的油墨仓行数。油墨仓库位按油墨模块 `INK-*` 命名（如 `INK-A1-01`），不套本标准的区/架/层/格码，故默认排除。
- 退出码：0=无行；1=有非标行；2=参数或连接/查询失败。
- 接线：未接入 `npm run validate`，按周手工跑；标准口径由 dev-20261213-016 落地。

## 11. 自动跑（不用手敲）

| 钩子 | 什么时候跑 | 拦什么 |
|---|---|---|
| `scripts/hooks/pre-commit` | 每次 `git commit` | `jjx-docs/sql/`（除 backups/）与 `jjx-docs/standards/` 下的删除/移动；`status-magic-baseline.json` 放大 |
| `scripts/hooks/commit-msg` | 每次 `git commit` | 提交信息必须有任务码 `dev-YYYYMMDD-NNN`，且该码真实存在于 `sys_task`（用只读账号 `jjx_ro` 校验；库不可达时只提醒不阻塞） |
| `scripts/hooks/pre-push` | 每次 `git push` | 建表闸（`scripts/check-model-baseline.sh`，表数基线 §15）红则拦；库不可达时只提醒不阻塞 |

单次跳过：`git commit --no-verify` / `git push --no-verify`（确认后果再用）。

## 12. npm 门禁（在 `jjx-web/` 下跑）

| 命令 | 查什么 |
|---|---|
| `npm run check:status-enums` | 状态魔法值（必须用具名枚举，基线只许缩小） |
| `npm run check:docs` | 文档规则（`history/`：登记 INDEX、BOM、命名；`modules/`：不带日期 + BOM） |
| `npm run check:collation:strict` | 全库字符串列 collation 统一（防跨表 JOIN 报 1267） |
| `npm run check:stock:strict` | 库存三本账对账（= `scripts/check-stock-summary.sh --strict`，含流水派生结存校验） |
| `npm run check:lot:strict` | 入库单/检验批 + 数量守恒巡检（= `scripts/check-inbound-lot-integrity.sh --strict`，九查） |
| `npm run check:doc-no` | 业务单号规则巡检（= `scripts/check-doc-no.sh`：规则键缺失 / 当天用量达 80% 容量 / 时间戳式编号回归） |
| `npm run validate` | 上面六条 + `vue-tsc --noEmit`（提交前自查跑这个） |


### 公共附件 V1-A 清理保护（2026-10-12；2026-10-13 部分解除）

- `scripts/db-clean-test-data.sh --execute` 已于 2026-10-13（任务 dev-20261013-044）**恢复**：全量清理一律包含产品资料；其余闸门不变（终端人工执行 + 今天的手工全库备份 + 手输库名 `jjx_erp_db`）。
- `scripts/clean-archive-ocr-data.sh --yes` **仍冻结**：旧档案清理无法证明公共附件无历史引用，仅允许不带 `--yes` 的只读预览。
- V1-A 清附件另有 `POST /system/attachment/refs/cleanup-preview` 预演（不物理删除）；迁移 271 的数据库 DELETE 触发器兜底仍在。迁移 271、272 需人工静态审查及备份后决定执行，尚未执行。

## 附件测试数据清理（dev-20261016-044）

`python3 scripts/attachment-cleanup.py` 默认只读：显示附件两表行数、全部待删文件及范围外保留目录；`--help` 查看参数。危险等级：🟢预览／🔴执行（清库 + 删除文件）。不能自动区分正式与测试附件，执行会清空 `sys_attachment_ref` 和 `sys_attachment`（含草稿、已软删、受控、LEGACY），重置自增号。

前置：Python 3.10+、mysql、现有迁移入口所需 bash/flock；操作人须先阻止上传和附件写入，脚本不操作服务。预览用只读账号 `jjx_ro`（可由 `JJX_RO_USER/JJX_RO_PASS` 覆盖）；执行沿用 `DB_HOST/DB_PORT/DB_NAME/DB_USER/DB_PASS`。

默认扫描当前 `upload/`（或 `JJX_UPLOAD_ROOT`）及旧 `jjx-server/upload/` 的附件专属目录，包括 `attachment-temp` 与产品/业务附件；`--upload-root` 可重复指定，覆盖默认根目录。即使两表已空，仍列出这些目录的历史孤儿文件。OCR `engineering-archive`、图标目录、`upload/backup` 和未知目录保留并逐项显示；这些保留目录不属于公共附件数据，不能用本工具清空整个上传盘。

1）预览：`python3 scripts/attachment-cleanup.py`。
2）用户手工准备今天的全库 SQL 备份（排除 `hr_employee`，遵守现行只留最新一份规则）；另手工归档文件。例如在仓库根执行 `tar -cf /手工文件备份.tar -C / home/administrator/jjx/upload home/administrator/jjx/jjx-server/upload`（自定义根目录需使用对应绝对路径去掉开头 `/`）；归档须放在待删目录外。脚本不生成或清理备份。
3）执行：`python3 scripts/attachment-cleanup.py --execute --task dev-YYYYMMDD-NNN --backup /手工全库.sql --files-backup /手工文件备份.tar --writes-paused`，只能在终端手工输入 `<数据库名> DELETE ALL ATTACHMENTS`。有待删文件时，逐个校验 tar 内字节一致才放行。

发现额外附件外键、业务表非空 `attachment_id/attachment_ids/attachment_ref_ids` 证据、软链接/硬链接/特殊文件或无法读取的目录即中止；须先处理关联测试业务，脚本不抹除业务证据。清库生成下一编号 `jjx-docs/sql/migrations/NN_attachment_test_cleanup.sql`，经 `db-migrate.sh` 校验全库备份、执行、记账并同名归档；只对当前会话关闭 FK 检查并 TRUNCATE 两表，**不摘除保护触发器**。确认两表为空且文件清单未变化后逐个删除文件，空目录保留。

非事务操作，库和磁盘无法一起回滚。SQL、记账、归档或文件删除失败会返回非零并保留错误，不自动重试；数据库可能已清空，磁盘文件可能部分删除。核查迁移账本/恢复记录后按迁移入口 `--record/--retry` 处理，勿盲目重跑；用户执行后需提交同名归档 SQL。脚本退出码 0=预览或执行成功，1=拒绝/中止/失败。

隔离验证：`python3 -m unittest discover -s scripts/tests -p test_attachment_cleanup.py`；不连真实数据库、不删除真实文件。


## 任务精确回写护栏（dev-20261017-003，承 sys_task 全表误刷事故 086）

`python3 scripts/task-update.py --help`。危险等级：🟢默认只读预览，🔴显式 `--execute` 仅写一个已登记任务（正常单行任务回写免备份）；不接受原始 SQL、任意表名或字段，不能批量操作。任务登记仍走 `task-register.sh`。

前置：Python 3.10+、`mysql`、`timeout`；`sys_task` 为 InnoDB。连接沿用本机脚本默认：`DB_HOST=127.0.0.1`、`DB_PORT=3306`、`DB_NAME=jjx_erp_db`；执行使用 `DB_USER/DB_PASS`（默认仓库 root 配置），预览使用只读 `JJX_RO_USER/JJX_RO_PASS`。密码经子进程环境传递，不放命令行。使用前确认这是已获授权的任务回写，工具不授予执行权限。

1）领取预览：`python3 scripts/task-update.py claim --task dev-YYYYMMDD-NNN --operator Codex --expect-status pending --text '领取本卡，开始实施'`。确认目标后加 `--execute`。领取仅允许待开始→进行中，写开始时间和执行者；状态已变会拒绝，不覆盖他人的领取。
2）追加进度：`python3 scripts/task-update.py note --task dev-YYYYMMDD-NNN --operator Codex --expect-status running --text '实际验证结果与遗留' --execute`。`note` 不改状态、归属和完成时间；复核者也可在对应授权下追加说明。
3）完成回写：`python3 scripts/task-update.py finish --task dev-YYYYMMDD-NNN --operator Codex --expect-status running --commit <本任务提交哈希> --text-file /tmp/本任务完成说明.txt --execute`。仅允许进行中→待审核，且执行者须与领取人一致；本地提交须存在且提交信息包含该任务码，成功写完成时间。

安全路径：完整精确任务码校验 → 默认只读预览或显式执行 → 事务中锁定唯一行、检查现状 → 固定 `WHERE task_code=精确码 AND task_id=主键 AND status=原状态 AND assignee_name=原领取人` 回写 → 立即读取 ROW_COUNT，必须等于1 → 回查实际字段和 CHAR_LENGTH → 最后 COMMIT。零行、多行、身份/状态不符、回查不一致或提交前异常均拒绝并回滚。会话启用 SQL_SAFE_UPDATES，文本用十六进制字面量，备注中的引号、换行或SQL片段只是数据。

只追加不覆盖：原 remark 加换行及带执行者的说明；合并后超过500字则原 remark 不动，将新说明追加至 description；description 超过TEXT字节上限时整单拒绝。结果 JSON 标明 `append_to`、`affected_rows`、`committed`，预览的 `affected_rows=0/committed=false` 不能当已写入。COMMIT响应丢失时返回非零并提示先只读核查，禁止直接重复执行。

边界：工具只能保护经过它的写入，**不能拦截绕过工具直接运行的 mysql/UPDATE**，也未修改数据库权限、CONVENTIONS 或强制所有 agent 改走该入口。批量订正、全表恢复不属于本工具能力；本卡没有新建权限/触发器或备份机制。

物料主数据新模型（dev-20261024-001）：`db-clean-test-data.sh` 的保留白名单新增 `inventory_attribute_template`，与物料分类和通用字典一同保留；不改变脚本危险等级或执行授权。结构/种子迁移 303/304 经 `db-migrate.sh` 执行，仍须用户手工全库备份；不自动清理旧物料、旧属性表或历史单据。

验证：`PYTHONDONTWRITEBYTECODE=1 python3 scripts/test-task-update.py` 为纯输入单元测试；加 `--mysql` 运行真实MySQL会话临时表事务回归。测试在自己的连接创建同名 TEMPORARY sys_task 遮蔽业务表，断连即消失，不持久建表、不写真实任务行、不启服务。覆盖多行误刷/零行/错目标行/写后异常回滚、原备注保留、溢出转 description、领取CAS及完成归属。工具与测试均退出0表示成功，非0为拒绝或失败；不跳过错误，不自动重试。

物料迁移期收尾（dev-20261024-015）：迁移309删除302旧规格双表，`db-clean-test-data.sh` 与 `00_clean_test_data.sql` 同步移除两表保留名单；未执行清库，脚本危险等级/用法/手工备份前置不变。表数基线仅收缩两张退役表。


## 库存迁移数据准备（dev-20261119-001）

脚本：`python3 scripts/inventory-migration.py --help`。🟢默认只读预览，🟡`--write`写新JSON和核对XLSX，不覆盖客户原文件、不写库、不启停服务。前置Python3、openpyxl、mysql与只读账号。

```bash
python3 scripts/inventory-migration.py --source /path/库存导入数据_客户确认版_20261119.xlsx
python3 scripts/inventory-migration.py --source /path/库存导入数据_客户确认版_20261119.xlsx --output /path/库存迁移数据_20261117.json --write
```

规则真源：[任务计划](../task-docs/dev-20261119-001-plan.md)。`--reference`可用只读参考JSON离线核查；生产资料不提交公开仓库。JSON由“即时库存→库存迁移数据维护”预检并导入；只有对应迁移权限可导入、补成本。

无服务一次性Java入口：`com.jjx.inventory.migration.InventoryMigrationCommand --help`；🟢`preview <JSON>`使用只读账号，🔴`import <JSON> --execute <准确在制任务码>`走同一正式服务和事务，不启动Spring应用或调度器。使用编译classes与Maven运行依赖classpath；连接环境变量`JJX_MIGRATION_URL/USER/PASS`，不要把口令写入命令或报告。执行前复核目标库、授权和手工备份条件。

## 后端单元测试（Java 21）—— 2026-12-01 立（任务 dev-20261201-020）

本机默认 `java -version` 是 25，Mockito 的 inline mock maker 在 25 下会报
`Could not modify all classes [class org.springframework.jdbc.core.JdbcTemplate ...]`，
`mvn test` 因此整批显示 Errors —— 这是环境假失败，不是代码缺陷。

```bash
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
export PATH="$JAVA_HOME/bin:$PATH"
java -version          # 应输出 openjdk 21
cd jjx-server && mvn -Dtest=PrintKitServiceTest -DfailIfNoTests=false test
```

1）`mvn -DskipTests compile` 用默认 JDK 25 也能通过，只有**跑测试**需要 21。
2）前端校验（`vue-tsc`、`vitest`）不受影响。
3）判读线索：出现 `Mockito is currently self-attaching` 是正常提示；出现 `Could not modify all classes` 先查 JDK 版本，不要先怀疑被测代码。
4）实测样例：`dev-20261127-004` 在 JDK 25 下 5 项报环境错，切到 21 后真实结果是 2 项断言失败，修完 10 项全过。


## 刀模机种关联体检与清理口径（dev-20261205-005）

🟢只读：`bash scripts/check-die-relation.sh`，或 `cd jjx-web && npm run check:die-relation`（已接入 `npm run validate`）。判定：有刀模但 DIE 关联为 0、存在悬空关联、存在空机种号 → 退出码 1；无有效机种的刀模只警告并列出前 10 个 DM 编号。

口径：机种号在 `engineering_resource_product_rel.machine_model`，不在 `engineering_die`；直读用只读视图 `v_die_machine_model`（迁移 452）。`engineering_resource_product_rel` 不再整表 TRUNCATE——DIE 行随刀模保留，全量含产品时只解除其 product_id；非 DIE 行照清。`db-clean-test-data.sh` 预览阶段打印「刀模机种关联: N 条（保留）」，执行后比对条数，变化即中止。

历史关联只能走迁移 451 的守卫流程回填（刀模=6407 且 DIE 关联=0，回填后校验 7815 条与悬空 0），不要手工拼 INSERT；刀模一旦重建、DM 编号变化，回填数据会整体悬空，必须重填并重新核对。

## 刀模登记表图片补导（dev-20261204-003）

`python3 scripts/die-register-images-import.py --help`：默认🟢只读预演；`--extract-only <目录>`或`--prepare`为🟡写文件，不执行SQL。前置：任务003刀模与机种关联已导入；读取当前库必须用jjx_ro。提取DrawingML原始图片对象，不依赖openpyxl对EMF的支持；按机种号定位唯一刀模，同刀模同原图内容去重，重复旧行、未导入机种及歧义关联图片单独留存。

```bash
python3 scripts/die-register-images-import.py --source <登记表.xlsx>
python3 scripts/die-register-images-import.py --source <登记表.xlsx> --extract-only <原图目录>
# Java辅助先生成EMF预览；POI与poi-scratchpad版本应一致（当前5.4.0）。
javac -cp <POI依赖类路径> -d <classes目录> scripts/java/DieEmfPreview.java
java -Djava.awt.headless=true -Xmx512m -cp <classes目录:POI依赖类路径> DieEmfPreview <原图目录> <预览目录>
python3 scripts/die-register-images-import.py --source <登记表.xlsx> --prepare --rendered-dir <预览目录> --upload-root <实际附件根目录> --output-dir <图片及清单目录> --migration jjx-docs/sql/migrations/<NN>_die_register_images.sql
# 🔴仅通过唯一入口落库；编号取账本/目录最大号+1，执行与备份遵守仓库规则。
bash scripts/db-migrate.sh <NN>_die_register_images.sql --yes --task dev-20261204-003 --backup <手工备份.sql>
```

渲染依赖可由Maven获取`org.apache.poi:poi-scratchpad:5.4.0`并结合现有POI类路径。辅助只生成PNG，不改变EMF原件。prepare采用相同内容复用、不同内容拒绝覆盖策略；迁移仅新增`BOUND`附件及`active`的`engineering_die`/`DIE_DRAWING`引用，可重复核验，不恢复用户已删除附件。没有服务生命周期操作，没有自动备份。导出目录含图片清单Excel及未挂载图片ZIP。此补导为离线工具，现有标准模板/登记表网页文字导入保持原实现，新的表内图片需使用本工具补导。
