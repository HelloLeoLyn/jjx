# JJX ERP 协作规范（备份/文档/命名/提交）

> **唯一真源**：本文件。多 agent（OpenClaw / Hermes / Codex）共享同一仓库 `/home/administrator/jjx`，所有与"落盘、命名、提交"相关的动作以本文件为准。
> 仓库根 `AGENTS.md` 是速查摘要；修改规范请改这里并同步摘要。

---

## 1. 路径总表

| 场景 | 固定位置 | 说明 |
|---|---|---|
| DB 全量备份 | **仓库内** `jjx-docs/sql/backups/`（`JJX_BACKUP_DIR` 可覆盖；**目录内只留最新一份**） | 只有三类必做（§2）：迁移/表结构变更、清库、批量 UPDATE/DELETE 或脏数据订正；**由用户手工做**，agent/脚本不再自动生成 |
| DB 表级/行级 guard 备份 | 同上（仓库内） | 仅**批量/破坏性订正**前做；登记任务/改一行状态**免做**；不写 `backup-index.tsv` |
| DB 迁移/上线脚本 | `jjx-docs/sql/migrations/`（待执行/最新）+ `jjx-docs/sql/migrations/applied/`（已执行，留仓库，见 §3） | 序号 `NN_<描述>.sql`；NN 取「applied 最大号与目录最大号的较大者 +1」；幂等优先 |
| 当时怎么做的（分析/方案/测试计划/报告/实施记录） | `jjx-docs/history/` | `<主题>[-dev-YYYYMMDD-NNN].md`；登记 `history/INDEX.md`；UTF-8 **带 BOM**。**默认按历史快照看待**，不保证反映当前实现 |
| 任务四件套（任务分析/任务方案/任务完成报告/任务验收报告） | `jjx-docs/task-docs/` | 扁平 `dev-YYYYMMDD-NNN-<类型>.md`（analysis/plan/completion/acceptance）；登记 `task-docs/INDEX.md`；UTF-8 **带 BOM**。**2026-10-12 起新产物放这里**；`history/` 存量不迁 |
| **现行真相（各模块当前状态）** | `jjx-docs/modules/<模块>.md` | 一个模块只允许一篇，不带日期；命名 `<模块>.md`；会过期、需定期复核；历史指针留在文末 |
| 手册 / 运维 / 排障（怎么干一件事） | `jjx-docs/guides/` | `<主题>-YYYYMMDD.md`；脚本命令手册也放这里 |
| 设计 / 流程 / 方案（为什么这么做） | `jjx-docs/design/` | `<主题>-YYYYMMDD.md`；业务流程、架构、方案 |
| 决策记录 | `jjx-docs/decisions/` | 一条决定一篇，带日期与状态 |
| 查事实（权限矩阵/清单/组件用法） | `jjx-docs/reference/` | 长期有效 |
| 文档库入口导航 | `jjx-docs/README.md` | "我要干嘛 → 看哪篇"（判断时效只看这张表，不看文件 mtime） |
| 打印模板/素材 | `jjx-docs/assets/` `jjx-docs/print_template/` | |
| 需求原始材料/归档 | `jjx-docs/requirements/` `jjx-docs/sources/` `jjx-docs/archive/` | |
| 文档门禁 | `scripts/check-docs.mjs`（`npm run check:docs`） | 扫 `history/`（R1 登记 INDEX、R2 BOM、R3 命名）、`modules/`（R4 不带日期 + BOM）与 `task-docs/`（R5 登记 INDEX、R6 BOM、R7 命名+类型） |
| 可执行脚本 | `scripts/` | 手动执行的脚本一律放这里（命名 `<对象>-<动作>.sh`）；**新增或修改必须同步 `jjx-docs/guides/scripts-commands-20260914.md`**，并补 `--help` + 危险等级（🟢只读/🟡写文件/🔴改数据库）+ 前置声明 |
| 每日工作记录（OpenClaw） | workspace `memory/YYYY-MM-DD.md` | 其他 agent 可选 |
| 临时/中间产物 | `/tmp` 或仓库 `.tmp/`（gitignore） | 当日清理，不进正式目录 |
| 任务登记 | `sys_task` 表 | `dev-YYYYMMDD-NNN` |

---

## 2. 数据库备份规范（按风险分级）

**2026-09-28 用户口径（覆盖本节下方所有"落仓库外 / 入库并推送 / 索引 backup-index.tsv / 脚本自动备份与自动清理"的表述）**：
备份放**仓库内** `jjx-docs/sql/backups/`、**由用户手工执行、只保留最新一份**（生成新份即删旧份，该目录内永远只有 1 份全库备份）；agent 与脚本**不再自动生成备份文件、不再写索引**，也不往仓库外放备份。
需要备份的只有三类——迁移/表结构变更、清库、批量 UPDATE/DELETE 或脏数据订正；**任务登记、单行 status/remark、幂等配置/字典新增一律免备份**。
脚本侧由「自动备份」改为「**校验手工备份存在才放行**」（`db-migrate.sh` / `db-clean-test-data.sh` 的自动备份逻辑另行改造）。

**触发时机**：破坏性操作、批量 UPDATE/DELETE、表结构变更、修复疑似脏数据、跨环境导数据前必须备份。

**风险分级（脚本自动执行，不靠自觉）**：
- **高风险 → 全库快照**：出现 `DROP / TRUNCATE / DELETE FROM / MODIFY / CHANGE / RENAME`、碰到 `sys_menu`/`sys_role_menu`、或**数据订正类 `UPDATE`**（非 `sys_config`/`sys_dict*`）→ 一律全库快照。
- **低风险 → 表级备份**：仅“建表 / 加列 / 加索引 / 新增配置”类迁移 → 只 `mysqldump` 本次涉及的库表；若涉及表都还不存在，退化为「全库结构快照（--no-data）」。
- **兜底**：任何情况都不允许“零备份”通过；无法识别影响面时按高风险处理。
- **覆盖**：迁移文件头可写 `-- risk: high|low` 显式声明（写 `low` 属降级，执行时打警告）。实现见 `scripts/db-migrate.sh` 的 `classify_risk()`。

**统一入口**：

```bash
bash scripts/db-migrate.sh <NN_xxx.sql> --yes --task dev-YYYYMMDD-NNN
# 备份 + 执行 + 记账 + 清理过期，一条命令；--keep-days N 改保留天数，--no-prune 跳过清理
```

**存放位置（2026-09-23 用户口径，恢复）**：备份默认落**仓库内** `jjx-docs/sql/backups/`（`JJX_BACKUP_DIR` 可覆盖），并**默认排除人事档案表 `hr_employee`**（含身份证密文/住址/电话）——即「**只排除人事档案表，其余都能入库/推送**」。索引同目录 `backup-index.tsv`（时间/类型/文件/md5/字节/表数/执行人/任务码）。备份产物**随任务提交推送**（除用户当次另有指示）。

**命名**：全库 `jjx_erp_db_backup_YYYYMMDD-HHmm[_tag].sql` / 表级 `jjx_table_backup_…` / 结构 `jjx_schema_snapshot_…`；表级/行级 guard 备份：`<表域>_<topic>_YYYYMMDD-HHmm[_tag].sql`。
- `<tag>` 用简短英文原因：`before-iqc-migration`、`before-biz-no-rule`、`daily`、`before-cleanup`。无 tag 表示例行。
- 文件头第 1~4 行注释写明：备份人（agent 名）、原因、风险与依据、涉及表、任务码（若有）。

**验证**：执行后必须 `md5sum` + `grep -c "CREATE TABLE"` 抽查，并在汇报里给出 md5。
**保留与清理（脚本自动）**：全库快照**每日只留最新一份**；三类快照超过 `KEEP_DAYS`（默认 14 天）自动删除；只动本脚本产物（`jjx_erp_db_backup_*` / `jjx_table_backup_*` / `jjx_schema_snapshot_*`），其它文件只提示不删。发布里程碑备份另行转移到团队外部存储长期保留。
**2026-09-23 用户确认**：该保留策略**同样适用于仓库内** `jjx-docs/sql/backups/`——仓内旧 dump 允许由脚本清理（每日只留最新一份全库快照），但删除必须登记 `backup-index.tsv`（留痕）；表级 guard 备份（`sys_task_register_*` 等）**同样入库**（用户选定方案①）。
**Git**：备份产物**默认入库并推送**（`.gitignore` 对 `jjx-docs/sql/backups/*.sql` 的忽略已于 2026-09-23 移除）；导出时**必须默认排除 `hr_employee`**，其它表可以入库。移除仓库口径的存量备忘：2026-09-22 曾有把历史 dump 移出仓库到 `~/jjx-backups/legacy-inrepo_20260922-*` 的动作，不回滚。**注意：仓库为公开，入库即永久留在 git 历史（改写历史属 §5 禁区）**，所以「排除人事档案」是硬要求。
**禁止**：备份写入 `memory/` 或临时目录（`/tmp`）。

**例外备案（2026-09-12 用户批准；2026-09-23 起已无必要——入库是默认口径）**：下列备案保留作历史参考。
已备案：`jjx-docs/sql/backups/jjx_erp_db_backup_20260912-1908_before-archive-ocr-task.sql`（任务码 dev-20260912-017）。
已备案：`jjx-docs/sql/backups/jjx_erp_db_backup_20260922-1211_no-hr-employee.sql`（任务码 dev-20260922-007，2026-09-22 用户「备份一份没有人事档案的全库数据提交并推送」）：
  用 `scripts/db-backup.sh --exclude-table hr_employee` 导出（113 表；hr_employee 的 CREATE/INSERT 已排除）；
  因 §2 现已默认忽略 `backups/*.sql`，入库需 `git add -f`；该文件作为“迁移链已移出仓库”后的**基线恢复 dump**。
已备案：`jjx-docs/sql/backups/jjx_erp_db_backup_20260922-1940_no-hr-employee.sql`（任务码 dev-20260922-027，2026-09-22 19:39 用户「数据库备份也是最新的吗 执行一下备份脚本提交」）：
  同口径刷新（`scripts/db-backup.sh --exclude-table hr_employee`，113 表 / 5667142B / md5 f3202cc2edc94daed0671e5b50655fff）；覆盖 12:11 那版之后的迁移 198~201（产品类型归一 / 质量菜单改名 / AI 菜单 / sys_config 列加长）与今日数据改动。
  旧版 1211 未删（如需删除属备份存量清理，须用户确认后独立任务+独立提交）。
**2026-09-23 22:12 用户拍板「清」**：1211（5,502,714B）与 1940（5,667,142B）两份已随**存量清理**删除（任务码 dev-20260923-055，独立提交），仓内只留最新的 `jjx_erp_db_backup_20260923-2132.sql`（113 表 / 5,827,559B / md5 1a6df7baad3d864212aac093d1fa63b3）；同日另定：表级 guard 备份同样入库。
已备案：`jjx-docs/sql/init/jjx_erp_db_backup_*_init-data-subset.sql`（**初始化数据交付物**，不是例行备份：按清单 `jjx-docs/sql/init/init-subset-tables.txt` 滚动重出，Git 只留最新一份；自任务码 dev-20260914-001 起）。

---

## 3. 迁移/上线 SQL 规范

- 位置：`jjx-docs/sql/migrations/`（仓库内**只保留未应用/最新**的迁移，见下条瘦身口径）
- **归档口径（2026-10-11 用户指令，dev-20261011-014 落地；覆盖 2026-09-22「成批移出仓库」旧口径）**：已应用的迁移**留在仓库内**，由 `db-migrate.sh` 在记账回查成功后按**原文件名**移入 `jjx-docs/sql/migrations/applied/`；**是否执行过以目标库 `ops.schema.applied` 为准，不看文件是否在 `applied/`**（换到另一套数据库时，已归档文件仍按该库账本判定）。归档移动属“`jjx-docs/sql/` 下移动”，pre-commit 只放行「同名 + 内容不变」的 `migrations/NN_x.sql → migrations/applied/NN_x.sql`（见 §5），其余仍拦。
  已知代价：已归档文件仍在仓库（可作链参考）；新环境建库仍推荐 `jjx-docs/sql/init/`（初始化数据出包）或全库 dump 恢复。
- **历史缺失文件不恢复（2026-10-14 用户指令，dev-20261014-010）**：`66–255` 共 **187 个号**的迁移文件已随历史 `rm` 事故移出仓库（`f96927a4` / `6758831e` / `938dfc99` / `5265d351` 等），**一律不回填**——其中 185 个虽可从 git 历史原样取回，按本口径也不恢复；`192`、`194` 本就不在任何历史提交里。**是否执行过一律以目标库 `ops.schema.applied` 为准**（缺失不影响 `db-migrate.sh --status`：它按库账本判定，不按仓内文件）。**禁止**按当前库结构反推伪造历史文件（例如"补一个 192/194"）。清单与证据：`jjx-docs/history/migration-file-gap-inventory-dev-20261014-010.md`。
- 命名：`NN_<描述>.sql`；NN = **max(`sys_config.ops.schema.applied` 最大号, 目录现存最大号) + 1**（不能只看目录——已应用的文件在仓库外，只看目录会撞号；实例：194 已应用但文件不在仓库，故下一个号取 195）；同批多阶段可 `NN_a_<desc>.sql / NN_b_<desc>.sql`（2026-09-07 决议 C1）
- 台账：`sys_config.ops.schema.applied`（`db-migrate.sh` 自动维护，最大号同步到 `ops.schema.version`）+ 每文件指纹 `ops.schema.file.<NN>`；已应用文件留 `migrations/applied/`（真源仍是库账本）；待执行/待归档清单用 `bash scripts/db-migrate.sh --status`
- 存量平铺 dated 文件（`jjx-docs/sql/2026*.sql`，含 20260906_unified_iqc_*）为历史遗留：不迁移、不重复；新迁移一律进 migrations/
- 内容要求：
  - 幂等优先（`ADD COLUMN IF NOT EXISTS` 不可用时，先查 information_schema 或 `WHERE NOT EXISTS` 守卫）
  - 破坏性语句（DROP/TRUNCATE/DELETE）必须显式注释原因，单独文件，禁止与建表混在一个"安全"文件里
  - **菜单插入必须显式给 `icon`**（合法 Element Plus 图标名，如 `Checked`）**或显式 NULL** —— 禁止依赖列默认值。
    背景（2026-09-22，dev-20260922-006）：`sys_menu.icon` 旧默认值是 `#`，迁移 179 建 menu 390「出货检验」漏填 → 落 `#` → 前端 `SidebarItem.vue` 的 `<component :is="item.icon">` 拿 `#` 当标签名 createElement → `InvalidCharacterError: tag name provided ('#')` 整页报错。列默认值本次已改 NULL，前端也加了非法值兜底不渲染，但**新菜单仍要显式给 icon**。
  - 文件编码 UTF-8；执行后登记 sys_task 或在本文件/任务描述留执行记录（时间、执行人 agent）
- 执行纪律：按风险决定是否备份 → 审阅 → 执行 → 验证 → 汇报
- **新表必须登记清理归属（2026-09-21 立，dev-20260921-024）**：任何新建业务表（`CREATE TABLE`）必须同步在 `jjx-docs/sql/00_clean_test_data.sql` 二选一登记 —— ① 加进对应模块段的 `TRUNCATE`；② 明确列入第 12 节「保留」清单，并在 `scripts/db-clean-test-data.sh` 的 `RETAINED_TABLES` 白名单里同步。
  门槛：`bash scripts/db-clean-test-data.sh`（只读体检）新增**覆盖率校验**，库表 − 清理清单 − 保留白名单 ≠ ∅ 直接中止清理。
  事前闸（2026-12-01 补，起因 dev-20261201-004/005/006）：`scripts/check-model-baseline.sh`（`npm run validate` + `pre-push`）对每张基础表查同一份归宿，只读文件、不连库，漏登记在 push 前即红。
  背景：`inventory_iqc_batch`（迁移 136 新建）未登记 → 清理时批次行残留成孤儿，明细 id 复用后又错挂到新单（2026-09-21 不合格品处置页「批次谱系」出现历史脏批次）。
- **唯一执行通道**：`bash scripts/db-migrate.sh`（默认只预览；执行加 `--yes --task dev-YYYYMMDD-NNN --backup <手工备份.sql>`）。内部固定顺序：校验手工备份（脚本**不自动备份**，2026-09-28 起）→ 逐条执行 → 记账并回查 → 移入 `migrations/applied/`；失败即停、SQL 可能部分生效、**不自动回滚**；失败/中断用 `--record`（人工核实已生效后补记账）/ `--retry`（显式重试）恢复，**禁止自动重跑**；写模式取同库 + 同目录两把锁。
  **不要直接 `mysql < file`**——应通过入口执行并保留版本记录。
  - 查看待执行 / 待归档：`bash scripts/db-migrate.sh --status`
  - 批量执行待办：`bash scripts/db-migrate.sh --all --yes --task dev-... --backup <备份.sql>`
  - 人工核实已生效后补记账 / 归档：`bash scripts/db-migrate.sh --record <NN> --yes --task dev-...`

---

## 4. 分析/方案/测试计划文档

- **任务四件套落 `jjx-docs/task-docs/`（2026-10-12 用户定，dev-20261012-046）**：以任务为单位的**任务分析 / 任务方案 / 任务完成报告 / 任务验收报告**放这里，扁平命名 `dev-YYYYMMDD-NNN-<类型>.md`（`analysis` / `plan` / `completion` / `acceptance`），登记 `task-docs/INDEX.md`，BOM 与内容骨架同本节；`history/` 保留存量与其余实施记录（**存量不迁**）。
- 位置：`jjx-docs/history/`；命名 `<主题>-dev-YYYYMMDD-NNN.md`（无任务码可退化为 `-YYYYMMDD.md`；存量 131 篇以现状为准，2026-09-07 决议 C2；2026-09-14 目录由 `analysis/` 改名 `history/`）
- 新文档**登记 `history/INDEX.md`**（或跑其再生命令）后随代码提交
- **UTF-8 带 BOM**（手机阅读不乱码），验证：
  ```bash
  python3 -c "d=open('文件','rb').read(); assert d[:3]==b'\xef\xbb\xbf'; d.decode('utf-8')"
  ```
- 只产 md，不产 PDF（2026-08-13 定）；要交付给用户时用 MEDIA 直接发文件
- **门禁**：`cd jjx-web && npm run check:docs`（已并入 `npm run validate`）。校验 history 4 条（R1 登记 INDEX.md、R2 UTF-8 BOM、R3 命名、R4 `modules/` 一篇不带日期）+ `task-docs/` 3 条（R5 登记 `task-docs/INDEX.md`、R6 BOM、R7 命名含类型）。存量债务在 `scripts/docs-baseline.json`，**只许缩小**（`--write-baseline` 收窄）
- 内容骨架：背景/现状证据（数据或代码行号）/方案/验证步骤/待确认点——数据说话，不写猜测

---

## 5. git 提交规范

- **任务完成即提交（2026-09-23 用户定，OpenClaw / Hermes / Codex 全适用）**：一个任务的代码/脚本/文档**做完并通过自查**（`npm run validate` / `mvn -o compile` 等）后，**由执行者直接 commit + push**，不必再等用户说“提交”。要求：
  - 提交信息必须**挂钩该任务码**（`commit-msg` 闸门强制校验），提交内容必须是**该任务的产物**（提交前 `git status` 核对，只 add 自己的文件；不混无关文件，也不提交他人在制品）；
  - 提交完成后**立刻**把对应 `sys_task.status` 置 `2`（待审核），并在 `remark`/`description` 写：改动清单 + **commit hash** + 验证结果 + 遗留项；
  - 例外：用户明确说“先别提交 / 只分析不改”时以用户指令为准；纯讨论与未落盘的方案不产生提交。
- **完成后报告格式（2026-10-11 用户定，全 agent 统一）**：每次任务收尾的**对话报告**按下面 **6 行固定模板**输出，逐行可核对（**任务码 + commit hash 必在**）；报告只留这 6 行，**背景/推理/命令长输出/逐条清单等细节不放报告**，写进 `sys_task.remark`（≤500 `CHAR_LENGTH`，超出用 `description`）或 `jjx-docs/history/` 文档。
  ```text
  任务码：dev-YYYYMMDD-NNN
  提交：<hash>（已 push）
  改：<N 个源文件，一句话>
  验：mvn / vue-tsc / check:docs / 基线 → 全过（没跑写未跑）
  DB：<迁移NN / 表 / 权限>（无则写 无）
  遗留：<一句话；无则写 无>
  ```
  **「改：N」口径（2026-10-12 用户定，dev-20261012-054）**：N **只数业务/代码源文件**（`.java` / `.vue` / `.ts` 等实现文件）。以下**不计入 N**，需要时另在半句或 DB 行说明：报告与 `INDEX.md` 登记行、指南/规范/设计等文档、**自动生成文件**（`components.d.ts` 等 `*.d.ts`、lock 文件）、备份文件、迁移 SQL。同一文件被多任务共改时，只计本任务的实际业务改动。
  示例：
  ```text
  任务码：dev-20261011-017
  提交：8600503d（已 push）
  改：1 个源文件（产品列表删「作业规范」行内动作）；另：迁移 267 + 表级 guard 备份 2 个非源文件
  验：mvn / vue-tsc / check:docs / 基线 → 全过
  DB：迁移 267 / sys_menu·sys_role_menu / 删 menu404+授权、405/406 重挂 407、补授 407 给 role16
  遗留：工程/产品角色需重新登录刷新权限快照
  ```
- **输出/沟通·层级编号规则（2026-10-11 用户定，全 agent 统一）**：凡**列选项 / 清单 / 层级 / 步骤**，一律按三级编号书写 —— **一级 `1）2）`；二级 `A) B)`；三级 `a) b)`**。要求：① 同级用同一种符号，不混用；② 不跳级（没有二级就不上三级）；③ 编号只用于「枚举/选项/步骤」，正文叙述与结论句**不编号**；④ 更细的层不再引入新符号（回到括号内文字或短横项）。与上面的「完成后报告格式」同处，沟通/输出一律照此。
- 分支：日常开发 `dev`；AI 个人分支按需（`ai/dahuang`）
- message 格式：`type(scope): 中文描述（任务码 dev-YYYYMMDD-NNN）`
  - type: `feat` `fix` `refactor` `docs` `style` `chore` `perf` `test`
  - 例：`fix(order-no): 销售订单单号统一 yyMMdd+3位（dev-20260907-012）`
- 一个提交只做一件事；**不混入无关文件**（提交前 `git status` 核对，只 add 自己的文件）
- `sys_task.remark` 为 `varchar(500)`：写前用 `CHAR_LENGTH` 预检，写后回查状态、长度与正文；禁止用 `2>/dev/null`、空 `catch` 等方式吞掉数据库错误。
- `git checkout -- <file>` 从暂存区恢复，文件已暂存时不等于回到 `HEAD`；确需回到当前提交须用 `git checkout HEAD -- <file>` 或 `git restore --source=HEAD --staged --worktree <file>`，并先确认不会覆盖他人改动。
- 严禁：`git reset --hard` / `git clean` / `git checkout .` / `git push -f`（force push 会从远端抹掉别人的提交）等会吞掉他人改动或历史的操作；确需回退先 `git stash` 并告知他人，恢复远端用正常 push 补回
- **永久保护**：禁止删除/移动 `jjx-docs/sql/`（历史 `backups/` 除外）和 `jjx-docs/standards/`。`jjx-docs/sql/backups/` 存量文件可在用户确认后，以独立清理任务和独立提交删除；看到他人删除状态仍先问，不自动恢复或提交。
- 推送：push 前先 fetch 确认无冲突；GitHub 走 `ssh://git@github.com/HelloLeoLyn/jjx.git dev`（本机 https 被全局改写，勿用默认 push）
- **闸门（git hooks，每个 clone 装一次）**：`bash scripts/install-hooks.sh` → 设置 `core.hooksPath=scripts/hooks`。已启用三个：
  - `pre-commit` 拦：① `jjx-docs/sql/`（`backups/` 除外）和 `jjx-docs/standards/` 下的删除/移出（**唯一新增例外**：`migrations/NN_x.sql → migrations/applied/NN_x.sql` 同名且内容不变的归档移动）；`backups/` 删除仅警告并允许 ② `status-magic-baseline.json` 新增条目或数值放大
  - `commit-msg` 拦：① 必须带任务码 `dev-YYYYMMDD-NNN`（关：`git config jjx.requireTaskCode false`）② 该码必须**真实存在于 sys_task**（用只读账号校验；关：`git config jjx.verifyTaskCode false`；库连不上时只提醒、不阻塞提交）
  - `pre-push` 拦：建表闸（`scripts/check-model-baseline.sh`，表数基线 §15）红则拦；库/只读账号不可达时只提醒、不阻塞（跳过：`git push --no-verify`）
  - 单次跳过：`git commit --no-verify`（确认过后果再用）；卸载：`git config --unset core.hooksPath`

---

## 6. 任务登记

- 开发任务统一 `sys_task`（kanban_module='dev'），任务码 `dev-YYYYMMDD-NNN`（查询时按数字排序）
- **取码唯一入口（2026-10-14 用户拍板改口径）**：`bash scripts/task-register.sh --title "<标题>" [--seq-mode redis|db]`。
  - **默认 `--seq-mode redis`**：Redis 计数器 `jjx:task:seq:<module>:<YYYYMMDD>` 用 `INCR` 取号（无 TTL，跨会话唯一）。
  - **双下限播种**：首次使用，或**清库/回滚/Redis 被清**导致计数器落后时，脚本先用 `max(库里当天最大号, git 历史当天最大号)` 抬升计数器下限，再 `INCR`；因此**已用号不会被重发**。
  - `--seq-mode db` 为旧行为兼容（库里当天最大号 +1，同样卡 git 下限）；Redis 不可达时脚本**自动回退 db 模式**，不阻塞登记。
  - **禁止**再手工按"库里 MAX+1"补号或写裸 `INSERT`：库里行被回滚清掉时该口径必然重发号（2026-10-14 事故：`dev-20261014-001/002/004` 各被两件事用过）。
  - 登记**免备份**；登记/改状态/写 remark 属单行可逆写入；脚本内置"撞唯一约束 → 重新取号重试 3 次"与"回查必须是当日最大号"。
- **库回滚/导入前后必须核对当天已用任务码（2026-10-14 事故口径）**：任何"用备份把库导回 / 恢复快照"的动作，**前后都要核对当天已用号**——比对 `git log --all --grep='dev-YYYYMMDD-'` 与 `sys_task` 当天行；若库里少了已提交过的号，先跑 `bash scripts/task-register.sh --dry-run` 确认"当天下限"已把 git 历史号算进去，再继续取号。当天事故：09:49 前后用 `jjx_erp_db_backup_20261014-0009.sql` 把库导回，抹掉了今晨 `sys_task` 行，导致 `dev-20261014-001/002/004` 被重复发放。
- **接单即置「进行中(1)」并记录开始时间与操作员（2026-10-13 用户定，全 agent 适用）**：谁接任务，**动手前**先把该任务置为进行中并留痕——
  即 `UPDATE sys_task SET status=1, start_time=NOW(), assignee_name='<操作员>', update_by='<操作员>' WHERE task_code='dev-YYYYMMDD-NNN';`
  记录「状态=进行中(1) + 开始时间(start_time) + 操作员(assignee_name/update_by)」；完成后置 `2` 并写 `completed_time=NOW()`。
  目的：状态流转可追溯（谁、何时开始，谁、何时结束）。与既有「完成后置 2」不冲突，属**新增前置**。
- 完成后状态置 `2`（待审核）并写 `completed_time=NOW()`，描述含：背景/方案/改动/提交 hash/验证待办；待用户审核后拖到已完成

---

### 6.1 Agent 任务书（2026-10-12 用户确认，dev-20261012-045）

- 默认使用短任务卡，必含目标、范围、关键约束、行为验收、交付方式、具体阻塞条件；不限制固定行数。
- 复杂任务按需增加数据库、跨模块依赖或交接背景；八段详细版只作参考，不要求填满。模板唯一真源：[Agent 任务书指南](../guides/agent-task-brief.md)，技能笔记只引用。
- 通用规则遵循 AGENTS.md 与本规范，任务书只强调关键约束及用户当次明确例外；不以模板更改提交推送、备份或服务授权规则。
- 验收先写用户可观察的行为及必要反例，再写最小验证命令；未验证项如实注明。
- 独立功能、不同授权或明确依赖才拆任务；代码、验证、报告通常在同一任务内闭环。
- 无关工作区改动不阻塞整任务；需要修改的共享文件被占用时遵守 §11，暂停相关工作并给出证据、影响范围、可继续工作和解除条件，不覆盖他人改动。

---

## 7. 会话间交接（多 agent）

- 交接用**落盘文件 + 绝对路径**，不在聊天里传长内容
- 重要结论写进仓库文档（如上路径）或本规范相关文件；跨 agent 需要周知的规则只放本文件与仓库根 AGENTS.md

---

## 8. 检查清单（每次动手前 10 秒）

- [ ] 这次是「讨论」还是「执行」？讨论 → 一个字都不落盘（§9）
- [ ] 这台机器装过 git 闸门吗？→ `bash scripts/install-hooks.sh`（每个 clone 一次）
- [ ] 这次会碰数据库吗？→ 按风险和用户选择决定是否备份（第 2 节）
- [ ] 产物文件路径/命名符合第 1 节？会不会和别人冲突？
- [ ] 会不会覆盖别人的未提交改动？（git status 核对）
- [ ] 提交信息带 type + 任务码？只含本次相关文件？

---

## 9. 讨论与执行边界（讨论不落盘；OpenClaw / Hermes / Codex 全部适用，无豁免）

**动手前先判请求类型**，判据如下：

| 类型 | 识别特征 | 允许的动作 |
|---|---|---|
| 讨论/征询 | "你有什么建议""要不要…""你觉得怎么搞""业内是不是…" | 只给判断 + 依据。**不落盘**：不改仓库文件、不动数据库、不建 cron、不提交 |
| 提问 | "是不是…""会不会…""为什么…" | 只给结论 + 证据（实际命令与实际输出） |
| 报障 | 贴报错、说"打不开"、说某个功能报错 | 只诊断：结论 + 命令 + 输出。**修复动作等用户明确指令** |
| 规模修正 | "不用那么复杂""算了""先放着" | 缩小范围，不新增产出物 |
| 执行 | "做 / 执行 / 改 / 写 / 建 / 你来" | 才动手，且**只做点名范围**：不顺手扩展、不顺手加码、不顺手优化邻近代码 |

补充约束：

- **拿不准就按"讨论"处理**，先问清三件事：动什么、动哪里、产出是什么，等用户点头再动。
- **落盘只发生在执行任务时**。备份、迁移、分析文档登记都属于"任务的一部分"，不是"顺手"；讨论阶段的产物要不要留由用户决定，agent 不自行撤销也不自行追加。
- 用户明确点名范围时（如"只做第 1 步"），越过范围的产出即为违规。
- **改代码必须有明确指令（2026-12-01 用户口径）**：业务代码、脚本、配置的修改，必须由用户在当轮说清「改哪个对象、改成什么」（例如「把出库单保存改成先校验库存再提交」）才算执行授权；只描述现象（「这里有问题」「报错了」）、征询（「能不能…」「要不要…」）、给方向（「优化一下」「参考 X 做」）或对方案说「可以」，都按**方案讨论**处理——先给方案（改哪里、怎么改、影响），不写代码、不改文件、不建卡、不提交；用户确认方案并给出明确修改指令后再动手。
- **服务生命周期必须逐次明示授权**：除非用户在当前请求中明确要求启动、停止、重启、重载、杀进程或替换运行实例，否则任何 agent 都不得执行此类操作。实施、构建、测试、部署准备、E2E 验证等请求均不隐含服务操作授权；完成后只能报告“需要重启”，由用户操作。该规则覆盖后端/前端开发服务、OCR、systemd、容器、后台进程、端口占用进程及同类运行态操作。健康检查、端口/进程查看、日志读取等只读诊断可按任务需要执行，但不得改变运行状态。

教训存档（2026-09-10）：Hermes 在与用户讨论运维方案期间，连续落了 2 个文档并改了 INDEX.md，被用户叫停并立此条。

### 9.1 提案不得静默覆盖用户既有规矩（2026-09-23 立）

- agent 自拟方案只是提案；即使用户同意“一起改”，也不得据此默认废止更早的明确用户规则。
- 修改 `CONVENTIONS.md` 等规范真源前，必须查该规则的提交历史和用户原始口径；发现冲突时，先明确写出“这会改变用户既有规则 X”，取得针对该冲突的确认后再改。
- 影响面较大的口径变更，提案必须列出被替换的旧规则、迁移影响与回退方式，不能只描述新方案的优点。

教训存档（2026-09-23）：备份目录提案曾把用户既有“默认仓内、全库仅排除 `hr_employee`”静默改为仓外默认，后由 `cefa35fc` 恢复。提案获准不等于旧规矩自动失效。

---

## 10. 权限面与强制手段（谁能写什么、靠什么拦）

**原则：能机械强制的写进闸门；不能强制的必须写清"没人拦得住，只能事后人审"，不要假装有约束。**

| 资源面 | 谁可写 | 强制手段 | 强度 |
|---|---|---|---|
| 数据库 `jjx_erp_db` 写（迁移 / 表结构变更 / 批量 DML） | 仅本机执行者，且必须走 `scripts/db-migrate.sh` | 入口脚本强制"**校验手工备份存在** → 再执行 → 写版本号"；无备份执行不了（2026-09-28：脚本不再代做备份；备份由用户手工放在 `jjx-docs/sql/backups/`，只留最新一份） | 半硬（root 仍可直连绕过） |
| 数据库 `jjx_erp_db` 写（低风险配置/字典新增，范围见 §2 低风险清单） | 用户点头后可由执行者直连 `mysql` 执行 | 脚本管不到：不做备份、不写 `ops.schema.version`，只留执行记录 → 事后人审 | 审计型 |
| 数据库**只读查看** | 任何人 → 用只读账号 `jjx_ro` | MySQL 授权（仅 SELECT；写操作返回 1142） | **硬** |
| `jjx-docs/sql/**`（`backups/` 除外）、`jjx-docs/standards/**` 的删除/移出（`migrations/applied/` 同名、内容不变的归档移动除外） | 无人（需用户批准） | `pre-commit` 拦截 | **硬** |
| `jjx-docs/sql/backups/**` 历史存量清理 | 用户确认后，独立任务与独立提交 | `pre-commit` 警告并放行 | 审计型 |
| `status-magic-baseline.json` 新增/放大 | 无人 | `pre-commit` 拦截（只许缩小） | **硬** |
| 新表（建表闸 §15） | 须走 §15.3 五步：提案 → 拍板 → 登记 `approvedNewTables` → 同步基线 → `db-migrate` | `pre-push` 拦截 + `npm run check:model-baseline`（并入 `validate`）+ `db-migrate.sh` 执行后复核（仅提示） | 半硬（可 `--no-verify` 绕过） |
| 文档规则（INDEX 登记 / BOM / 命名 / `current/` 一模块一篇） | 任何人，须过门禁 | `npm run check:docs`（已并入 `validate`） | 硬（需主动跑；建议开工自检） |
| 提交信息任务码（且须真实登记） | 任何人 | `commit-msg` 默认硬拦：① 必须带码 ② 用只读账号查 `sys_task` 确认该码真实存在（库不可达时放行不阻塞）。开关 `jjx.requireTaskCode` / `jjx.verifyTaskCode`；单次跳过 `--no-verify` | **硬**（可自行关闭，弱化点） |
| 业务代码文件 | Codex / Hermes / OpenClaw | 无（靠分工与评审） | 未强制 |
| 讨论阶段是否落盘 | 无人在意 | 无（§9 只约束自觉，机器判不了） | 未强制 |

**分工（按能力定，不按意愿定）**
- **数据库写**：本机执行者（用户 / Hermes）。Codex 沙箱连不上 MySQL —— 它只写代码文件 + 跑编译，SQL 落文件由本机执行。
- **提交**：有 git 写权限的 agent；提交前必须过 `core.hooksPath`（`bash scripts/install-hooks.sh`）。
- **只读排查**：任何 agent 一律用 `jjx_ro`，不要用 root 查数据。

**只读账号**
```bash
mysql -h127.0.0.1 -u jjx_ro -pjjx_ro_2026 jjx_erp_db   # SELECT only
# 撤销：DROP USER 'jjx_ro'@'127.0.0.1', 'jjx_ro'@'localhost';
```

**开工自检（一条命令把上面能查的都查了）**
```bash
bash scripts/agent-preflight.sh
```

---

## 11. 多 agent 并行协作（2026-09-14 立；同仓多会话实测踩坑后固化）

同一仓库同时有 **OpenClaw / Hermes / Codex / 用户手动** 在改，以下四条为**硬规则**（违反按越界处理）：

1. **任务即锁**：动手前在 `sys_task` 登记任务（`dev-YYYYMMDD-NNN`），并在任务描述里写**白名单文件**；同一文件同一时间只允许一个任务在改——白名单外的文件只读。
2. **提交纪律**：`git commit` 前先看 `git diff --cached --stat`，确认暂存区**只含本任务文件**；同一文件里混着别的任务/会话改动时，用 `git add -p` 精确挑 hunk；发现别人 staged 的内容先 `git restore --staged <file>` 再提交。
3. **禁改清单**：`AGENTS.md`（写入需用户明确批准）、`jjx-docs/sql/`、`jjx-docs/standards/` 下的文件**禁删禁移**（pre-commit 拦；**例外**：`db-migrate.sh` 的 `migrations/NN_x.sql → migrations/applied/NN_x.sql` 同名、内容不变归档）；别人的 `M/D/??` 一律**不还原**（还原前必须问用户）。
4. **归属只认基线**：任务开始时把 `git status --short` 存档为基线 —— 基线里已有的 `M/D/??` 是别人的，绝不动；开始后才出现的才是越界嫌疑，先取证（时间戳/进程/提交记录）再报告用户。

配套：开工先跑 `bash scripts/agent-preflight.sh`；冲突仲裁口径＝**谁先提交谁算**，后来者 rebase 或让；整体路线见 `jjx-docs/guides/master-plan-20260914.md` 第 5 节。
- **操作层细则（2026-10-16 立，dev-20261016-078）**：派卡 / 认领（CAS）/ 任务书必填项 / 完成与验收模板 / 人机交互口令（含反跑偏与反术语幻想）见 [`multi-agent-protocol.md`](./multi-agent-protocol.md)。本节四条铁律原文不变，该文件不废止任何旧规。

---

## 12. 人员显示名与账号列（2026-09-21 立；报价单列表销售员不一致实例）

**规则：显示类 `*Name` 字段一律写显示名（`nick_name`），账号名只进账号列。**

- 写显示名字段（销售员/销售负责人、检验人、审核人、操作人、设计人、报告人、发送人、看板处理人…）→ `SecurityUtils.getDisplayName()`（= `getRealName()`，为空回退 `getUsername()`）
- 账号语义列（`create_by` / `update_by` / `operLog.username` / 事件 `triggerUserName`）→ `SecurityUtils.getUsername()`，**不要**改成显示名
- 禁止在显示字段里用 `SecurityUtils.getUsername()`；新增显示字段时同此
- 存量归一：`jjx-docs/sql/migrations/148_display_name_normalize.sql`（59 列，幂等）；同类列清单一并记录在该文件头部注释里
- 判定口径：同一人两条单据显示不同（`zhangmuhua` vs `张慕华`）＝该字段被两条写入路径分别写了账号名与姓名，先查写入方（对应 `set*Name(...)` 的取值来源），不要改前端显示

---

## 13. 库存口径铁律（2026-09-23 立；起因：看板任务 2192 原料入成品仓、2199 台账看不懂）

**一句话：以「流水」为唯一真源；余额是派生值；原始量不可改，纠错只能冲销。**

库存分三层，各有各的可改性：

| 层 | 载体 | 可改性 |
|---|---|---|
| ① 单据层 | `inventory_inbound_order/item`、`inventory_outbound_order/item`（原始凭证） | **不可改**，错了只能开红字/冲销单（`-R` 单） |
| ② 流水层 | `inventory_transaction`（每笔带 `before_quantity → after_quantity`、来源单据、操作人） | **只增不改**（append-only），是唯一审计依据 |
| ③ 余额层 | `inventory_stock_item`（批次结存）、`inventory_stock`（物料汇总） | **派生值**，必须能由 ①② 重算一致 |

**五条铁律**：
1. **原始凭证不可改**：入库/出库单只能红冲，禁止直接改数量/删除；
2. **流水只增不改**：纠错用**反向凭证**，禁止 UPDATE/DELETE 流水行；
3. **余额是派生值**：`结存 = 累计入库 − 累计出库 ± 盘点调整`，必须可由流水重算；页面/报表**必须给「收/发/结存」三栏**，只给结存视为缺陷；
4. **变动唯一入口**：任何库存数量变动**只允许**走 `InventoryStockMutationService.applyDelta(stock, delta, transaction)`（强制带流水类型、不允许为负），**禁止**直接 `UPDATE inventory_stock_item.quantity` / `inventory_stock.total_quantity`；新增变动类型必须同时在 `TransactionTypeEnum` 与 `inventory_transaction.transaction_type` 登记；
5. **批次可追溯**：批次 → 入库单（→ 供应商/来料检验）→ 出库单（→ 工单/销售单）→ 成品批次，链路字段（`batch_no`/`source_*`/`lot_id`）不得省略。

**强制手段（门禁）**：
- `npm run validate` → `check:stock:strict`（= `scripts/check-stock-summary.sh --strict`）：校验 ①汇总=批次合计 ②/③孤儿行 **④批次结存=流水派生结存 ⑤有流水无批次行**；任一不为 0 即 CI/提交前失败；
- 新增/修改库存写入路径时，必须跑一次该脚本并让五项全 0。

**选型说明（为什么批次表不存"累计入库/累计出库"两列）**：那会引入**第二真源**（列 vs 流水可能不一致）。本系统选择"余额表只存结存、收/发由流水聚合"（与 SAP 的 MCHB + 物料凭证同思路）；确有性能需要时再做物化，且物化值必须可重算。

## 14. 数据建模评审：新表 vs 配置 / 字典 / 属性（2026-09-24 立；起因：抽样方案 `quality_sampling_plan` 只有 8 行的讨论）

**一句话：新建表之前，先回答「这份数据能不能用 系统配置 / 字典 / 属性 装」——能装就别建表。**

**判据（默认优先走配置/字典/属性）**
- 行数少（经验阈值 **< 20 行**）、结构简单（键值对或单值）、基本不变、只给人看/选 → 走 `sys_config`（系统参数）/ `sys_dict`（字典）/ 现有表的 JSON 属性列
- 典型：状态枚举、单据类型、检验水平、费率/比例/开关类参数

**仍应建表的例外（两类）**
1. 一行含**多个数值字段**且有**区间/范围语义**（例：批量区间 → 抽检数 / Ac / Re），或需要**库级校验**（区间不重叠、允收<拒收等）；
2. 会被**业务单据引用**（外键、会落进业务数据），或需要**独立权限点 + 独立管理页 + 变更留痕**。

**硬压成配置时的已知代价（选了就要知情并记录）**：失去类型与 SQL 查询能力（只能在 Java/Vue 解析 JSON）、失去库级校验、多维度扩展（按客户/产品/严格度分档）会撑不住。

**配套要求**
- 配置/字典类数据**必须随迁移脚本**进新环境（写成幂等 INSERT 迁移），**不放**初始化数据清单（清单只放"从生产库导出的正式业务数据"）；
- 用 JSON 作配置值时注意列宽（`sys_config.config_value` 现为 `varchar(2000)`，超长会写入失败）。

**首个落地案例**：`quality_sampling_plan`（8 行、无迁移来源）→ 改为 `sys_config.quality.sampling_plan`（JSON），见 dev-20260924-021。

- 新增表先看 §15。

## 15. 建表闸与表数基线（2026-09-28 立；起因：IQC 处置按类型拆 6 张表、全库 124 张）

### 15.1 默认拒绝

以下情形默认不新建类型表：

1. 只是现有业务的类型或状态变体 → 在现有表增加 `type` / `action_type` 字段；
2. 只是汇总或派生值 → 默认由事实重算；
3. 行数少、结构简单、基本不变 → 使用 `sys_config` / `sys_dict` / 现有表 JSON 属性（见 §14）；
4. 只是为了页面展示方便 → 不建表，由后端只读聚合；
5. 与现有表职责重叠、会成为第二真源 → 先合并。

### 15.2 建表准入

允许建表必须同时满足下列条件中的至少 4 条：

1. 是独立业务对象，有自己的生命周期或状态机，不是别的对象的类型或变体；
2. 会被外键引用或落入业务数据；
3. 存在一对多 / 多对多关系，或需要库级约束（唯一、外键、CHECK、区间等）；
4. 规模与查询能力超出配置、字典或 JSON 的承载范围；
5. 需要独立权限点、管理页与变更留痕；
6. 能证明无法复用现有表。

### 15.3 例外机制

本节不是绝对禁止建表。确实有独立生命周期的对象（例如委外加工单）可以新建，但必须依次完成：

1. 提案：说明为什么不能复用、与现有表的关系、迁移与兼容方案、回滚方案及风险；
2. 用户拍板；
3. 在本节的**例外清单**登记任务码、日期、理由和提案链接；
4. 同步表数基线；
5. 走 `db-migrate.sh`，并先备份。

当前例外清单：见 `scripts/model-baseline.json` 的 `approvedNewTables`（机器可读真源；每条必须带任务码/日期/提案链接，否则 `check-model-baseline.sh` 报红）。已登记：

| 表 | 任务码 | 日期 | 提案链接 | 说明 |
|---|---|---|---|---|
| `sys_event_var` | dev-20260928-044 | 2026-09-28 | `jjx-docs/history/event-var-registry-automation-review-dev-20260923-037.md` | 事件变量累积表（二期）；事后补登记（dev-20260928-046），**用户 2026-09-28 拍板确认** |
| `engineering_die_usage` | dev-20261202-008 | 2026-12-02 | `jjx-docs/history/die-usage-ledger-design-dev-20261202-008.md` | 刀模领用/归还台账（与 engineering_die 1:N）；用户 2026-12-02 选定「1A 领用/归还 + 使用记录」 |

### 15.4 字段级闸

新增列同样必须通过 §14 判据。列名与类型必须符合现有命名规范：关联键使用 `_id`，时间使用 `_time`，状态使用枚举 code，金额使用 `decimal` 并登记精度。禁止用“补丁列”代替“补丁表”。

### 15.5 派生值口径

派生值默认不落库、由事实重算；但“保存时一次算出的真源快照”除外。先例为 BOM `actual_issue_qty`：按 dev-20260918-002/003 定案，保存时重算并落库，下游只读这一列。此类字段必须登记“可由什么重算”以及对应巡检脚本。

### 15.6 反向指标

出现以下任一情形，说明设计可能跑偏：

1. 表名带类型后缀（如 `_scrap` / `_rework` / `_return` 等）；
2. 同一实体出现至少 3 张同构表；
3. 页面按表拆 Tab。此项为人工评审项，不做自动门禁。

### 15.7 表数基线机制

表数基线不是纯数字，而是当前表名清单 `tables` 加已批准例外清单 `approvedNewTables`。每条批准例外必须带任务码、日期和提案链接。基线允许受控增长；每次增长必须对应一条批准记录。门禁脚本为 `scripts/check-model-baseline.sh`，基线文件为 `scripts/model-baseline.json`。

## 16. 字符集与排序规则（collation，2026-10-14 立；起因：附件引用表 ERROR 1267 事故，dev-20261014-006）

**一句话**：全库字符串列一律 `utf8mb4_unicode_ci`；建表/加列/改列必须**显式**写 `CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci`，**禁止只写 `DEFAULT CHARSET=utf8mb4`**。

1. **默认口径**：所有字符串列与表默认排序规则统一为 `utf8mb4_unicode_ci`（库默认同此）。
2. **必须显式 COLLATE**：`CREATE TABLE` / `ADD COLUMN` / `MODIFY` / `CONVERT TO` 里凡出现 `CHARACTER SET`/`CHARSET`，同一条语句必须带 `COLLATE`。只写 `DEFAULT CHARSET=utf8mb4` 时 **MySQL 8 会取字符集自带默认 `utf8mb4_0900_ai_ci`**（不是库默认），与库内其他列混排后，跨表字符串等值连接即报 `ERROR 1267 Illegal mix of collations`——实例：迁移 271 建 `sys_attachment_ref` 漏写 `COLLATE`，撞上 `sys_dict_item.item_key`；订正见迁移 278。
3. **刻意例外**：确有需要非 `utf8mb4_unicode_ci` 的列（如 `sys_attachment.source_type`/`upload_key` 用 `ascii_bin`），必须在迁移注释里写明理由，且同样显式写 `COLLATE`。
4. **门禁（两层）**：
   - 静态：`node scripts/check-migration-collation.mjs` —— 扫 `jjx-docs/sql/migrations/`（不含已执行的 `applied/`），语句含 `CHARSET`/`CHARACTER SET` 却无 `COLLATE` 即报错；已挂进 `jjx-web` 的 `validate` 链。
   - 动态：`bash scripts/check-collation.sh --strict` —— 漂移必须为 0；危险面扫「同名列」+「已知异名连接键对」（如 `sys_dict_item.item_key ↔ sys_attachment_ref.document_type`、`material_code`、`order_no`），因为只按同名列匹配会漏掉真正炸的异名键。
5. **新迁移收尾**：执行后必须跑 `bash scripts/check-collation.sh --strict`，漂移 0 才算完成。

## 17. 数据库查询与 JOIN 规范（2026-12-01 立；起因：用户反馈「SQL 代码写得乱七八糟」——Service 里随手拼多表、跨聚合 join 后映射实体）

**一句话：每个 SQL 必须有归属——写模型进聚合 Repository，读模型进独立 QueryMapper；JOIN 只允许「聚合内加载」和「读模型展示」两种理由，单查询 ≤ 3 表；跨聚合取数一律「主表单表 + 批量 IN + 内存组装」。**

### 17.1 归属：写模型 / 读模型分开

| 模型 | 载体 | 允许的 JOIN | 返回类型 |
|---|---|---|---|
| 写模型（事务侧） | 聚合根 Repository | 同一聚合根内的表（如 `sales_order` + `sales_order_item`），一次加载聚合 | 领域对象 / 聚合 |
| 读模型（展示/报表侧） | 独立的 QueryMapper / ReadModel | 可 JOIN，服务于列表页 / 详情页 | DTO / VO |

1. **禁止跨聚合 JOIN**：聚合之间只通过 ID 引用；需要另一聚合的字段时走 17.4 的固定写法，不得 `sales_order JOIN sys_user`。
2. **Service / Controller 不得出现多表 SQL**：`@Select` 多表、XML 多表、`join` 关键字都算，只调用 Repository / QueryMapper。
3. **返回类型不混用**：写模型不得返回拼凑 DTO，读模型不得返回领域实体。

### 17.2 JOIN 准入（四条必须同时满足）

1. 关联字段**有索引**，两边**数据类型与 collation 完全一致**（collation 口径见 §16）。
2. 驱动表经 `WHERE` 过滤后结果集可控，禁止大表驱动。
3. 业务理由明确（聚合内加载 / 读模型展示），在代码注释或方法名里写明，如 `selectOrderDetailForList`。
4. 只取需要的列（禁止 `SELECT *` 参与 JOIN）；`ON` / `WHERE` 上禁止对关联字段做函数运算或隐式类型转换。

### 17.3 表数上限

1. 读模型单查询参与 JOIN 的表 **≤ 3 张**（计数口径：`FROM` 与每个 `JOIN` 各计 1 张）。
2. 超过 3 张时的两条出路，任选其一：a) 主表单表查询 + 批量 `IN` 组装；b) 建 CQRS 宽表 / 投影表后单表查。
3. **报表 / 离线分析 / 低频后台查询**不受 3 表限制，但必须同时满足：SQL 注释标注「报表查询，豁免 3 表基线」+ 写明理由，并以 `EXPLAIN` 执行计划为准。

### 17.4 跨聚合取数固定写法（不得改用跨聚合 JOIN）

```java
// 1. 单表查询主聚合
List<SalesOrder> orders = orderRepository.findByCustomerId(customerId);
// 2. 收集关联 ID
Set<Long> userIds = orders.stream().map(SalesOrder::getSalesId).collect(Collectors.toSet());
// 3. 批量 IN 单表查询
Map<Long, SysUser> userMap = userRepository.findByIds(userIds).stream()
        .collect(Collectors.toMap(SysUser::getUserId, u -> u));
// 4. 内存组装 DTO（缺失时给占位，不抛异常、不回表逐条查）
```

### 17.5 禁止事项（硬性）

1. Controller / Service 里直接写多表 SQL。
2. 跨聚合 JOIN 后把结果映射成领域实体。
3. 用 JOIN 解决 N+1 而不评估索引与结果集大小。
4. 一个 SQL 里 JOIN 超过 3 张表却不走 17.3 的替代方案（报表场景未标注同样算违规）。
5. 在 JOIN 的 `ON` / `WHERE` 中对关联字段做函数运算或隐式转换。

### 17.6 AI 输出要求（生成或评审任何查询代码时）

1. 先说明该查询属于写模型还是读模型。
2. 若使用 JOIN，说明属于「聚合内」还是「读模型展示」，并确认关联字段有索引。
3. 跨聚合数据一律用 17.4 的模式，不得图省事 JOIN。
4. 超过 3 表 JOIN 时主动提示，并给出拆分方案或宽表方案。
5. 返回类型按 17.1 的表格，不得混用。

### 17.7 门禁

暂无自动脚本（Java 侧 SQL 归属识别成本高），暂为 review + 抽查项：新增或修改读模型 SQL 时，在任务 `remark` 里贴 `EXPLAIN` 关键行（`type` / `key` / `rows`）；后续如需脚本化另立任务。

## 17. 数据库查询与 JOIN 规范（2026-12-01 立；起因：用户反馈「SQL 代码写得乱七八糟」——Service 里随手拼多表、跨聚合 join 后映射实体）

**一句话：每个 SQL 必须有归属——写模型进聚合 Repository，读模型进独立 QueryMapper；JOIN 只允许「聚合内加载」和「读模型展示」两种理由，单查询 ≤ 3 表；跨聚合取数一律「主表单表 + 批量 IN + 内存组装」。**

### 17.1 归属：写模型 / 读模型分开

| 模型 | 载体 | 允许的 JOIN | 返回类型 |
|---|---|---|---|
| 写模型（事务侧） | 聚合根 Repository | 同一聚合根内的表（如 `sales_order` + `sales_order_item`），一次加载聚合 | 领域对象 / 聚合 |
| 读模型（展示/报表侧） | 独立的 QueryMapper / ReadModel | 可 JOIN，服务于列表页 / 详情页 | DTO / VO |

1. **禁止跨聚合 JOIN**：聚合之间只通过 ID 引用；需要另一聚合的字段时走 17.4 的固定写法，不得 `sales_order JOIN sys_user`。
2. **Service / Controller 不得出现多表 SQL**：`@Select` 多表、XML 多表、`join` 关键字都算，只调用 Repository / QueryMapper。
3. **返回类型不混用**：写模型不得返回拼凑 DTO，读模型不得返回领域实体。

### 17.2 JOIN 准入（四条必须同时满足）

1. 关联字段**有索引**，两边**数据类型与 collation 完全一致**（collation 口径见 §16）。
2. 驱动表经 `WHERE` 过滤后结果集可控，禁止大表驱动。
3. 业务理由明确（聚合内加载 / 读模型展示），在代码注释或方法名里写明，如 `selectOrderDetailForList`。
4. 只取需要的列（禁止 `SELECT *` 参与 JOIN）；`ON` / `WHERE` 上禁止对关联字段做函数运算或隐式类型转换。

### 17.3 表数上限

1. 读模型单查询参与 JOIN 的表 **≤ 3 张**（计数口径：`FROM` 与每个 `JOIN` 各计 1 张）。
2. 超过 3 张时的两条出路，任选其一：a) 主表单表查询 + 批量 `IN` 组装；b) 建 CQRS 宽表 / 投影表后单表查。
3. **报表 / 离线分析 / 低频后台查询**不受 3 表限制，但必须同时满足：SQL 注释标注「报表查询，豁免 3 表基线」+ 写明理由，并以 `EXPLAIN` 执行计划为准。

### 17.4 跨聚合取数固定写法（不得改用跨聚合 JOIN）

```java
// 1. 单表查询主聚合
List<SalesOrder> orders = orderRepository.findByCustomerId(customerId);
// 2. 收集关联 ID
Set<Long> userIds = orders.stream().map(SalesOrder::getSalesId).collect(Collectors.toSet());
// 3. 批量 IN 单表查询
Map<Long, SysUser> userMap = userRepository.findByIds(userIds).stream()
        .collect(Collectors.toMap(SysUser::getUserId, u -> u));
// 4. 内存组装 DTO（缺失时给占位，不抛异常、不回表逐条查）
```

### 17.5 禁止事项（硬性）

1. Controller / Service 里直接写多表 SQL。
2. 跨聚合 JOIN 后把结果映射成领域实体。
3. 用 JOIN 解决 N+1 而不评估索引与结果集大小。
4. 一个 SQL 里 JOIN 超过 3 张表却不走 17.3 的替代方案（报表场景未标注同样算违规）。
5. 在 JOIN 的 `ON` / `WHERE` 中对关联字段做函数运算或隐式转换。

### 17.6 AI 输出要求（生成或评审任何查询代码时）

1. 先说明该查询属于写模型还是读模型。
2. 若使用 JOIN，说明属于「聚合内」还是「读模型展示」，并确认关联字段有索引。
3. 跨聚合数据一律用 17.4 的模式，不得图省事 JOIN。
4. 超过 3 表 JOIN 时主动提示，并给出拆分方案或宽表方案。
5. 返回类型按 17.1 的表格，不得混用。

### 17.7 门禁

暂无自动脚本（Java 侧 SQL 归属识别成本高），暂为 review + 抽查项：新增或修改读模型 SQL 时，在任务 `remark` 里贴 `EXPLAIN` 关键行（`type` / `key` / `rows`）；后续如需脚本化另立任务。

## 18. 功能操作入口（2026-12-16 用户立规）

1. 功能/写操作（发送、回签、审核、编辑、删除、确认等）的入口统一放在列表行操作、页面工具栏，或从这些入口打开的弹窗/表单中。
2. 详情页、详情抽屉、只读弹窗只展示信息，不放置写操作按钮；列表已有的操作不得在详情里重复放一份。
3. 例外必须由用户在当次明确批准并说明原因；未经批准不得把写操作塞进详情。
4. 列表行操作必须有明确的显隐条件（订单/单据状态、数据是否齐套）和权限控制，不能无条件铺开。
5. 弹窗可以承载表单和提交动作，但必须由列表行操作或页面工具栏进入；不得只有打开详情后才能找到功能入口。
6. 已有详情内的写操作应按本规则在相关任务中移除，只保留只读状态/记录展示；详情中的记录列表仍可保留查看。
