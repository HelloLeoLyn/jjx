# JJX Agent Engineering Rules

## 协作与沟通规则入口（dev-20261016-085）

涉及 JJX 的答疑、讨论、建议、出卡、领取、执行或验收前，必须读取 [多 Agent 协作交互规则](jjx-docs/standards/multi-agent-protocol.md)（本机绝对路径：`/home/administrator/jjx/jjx-docs/standards/multi-agent-protocol.md`；原任务 3380 / dev-20261016-078，优化任务 dev-20261016-082）。新会话先加载；已有会话尚未加载或获知规则更新时，在下一次 JJX 回复/动作前补读。每轮按已加载规则判断讨论与执行、使用完整问题名称、区分事实与推断，不逐轮复述检查表，也不以读取规则为由额外写文件或改库。
只引用这一真源，不复制正文、不自建替代模板；用户当前明确指令优先，既有 CONVENTIONS 与服务操作授权规则仍适用。无法读取时说明具体路径及受阻范围，不宣称已加载。


## Agent 任务书入口（dev-20261012-045）

编写、登记或交接 JJX 任务书前，必须读取 [任务书指南](jjx-docs/guides/agent-task-brief.md)（本机绝对路径：`/home/administrator/jjx/jjx-docs/guides/agent-task-brief.md`）。默认使用短任务卡，复杂内容按需补充；只引用该真源，不复制模板正文。已有会话尚未加载本规则时，在下一次出任务书前重新读取指南。通用规则仍遵循本文件与 CONVENTIONS，不以模板覆盖用户当次指令。

## Discuss vs execute — never write files while discussing (applies to ALL agents: OpenClaw / Hermes / Codex)

Judge the request type BEFORE touching anything:

- **Discuss / opinion** ("你有什么建议", "要不要…", "你觉得怎么搞", "业内是不是…") → opinion + evidence only. No repo file writes, no DB changes, no cron, no commits.
- **Question** ("是不是…", "为什么…") → give the fact plus the command/output that proves it.
- **Bug report** (pasted error, "打不开") → diagnose only (conclusion + command + output); do NOT apply the fix until explicitly told.
- **Scope correction** ("不用那么复杂", "算了") → shrink the scope; do not add deliverables.
- **Execute** ("做 / 执行 / 改 / 写 / 建 / 你来") → only then act, **only within the named scope**, no drive-by extras.
- **Code-change tasks need an explicit instruction** (2026-12-01 user rule) — 描述现象、征询（"能不能…"）、给方向（"优化一下""参考 X 做"）或对方案点头，只是**方案讨论**，不是改代码授权；先给方案（改哪个对象、怎么改、影响），等用户明确说「改成…」再动手。

Unsure which it is → treat it as discuss and ask three things first: what to touch, where, what the deliverable is.
Writing files is legitimate only as part of an executed task (backups / migrations / doc registration are part of the task, not "顺便"). Full rule: `jjx-docs/standards/CONVENTIONS.md` §9.

**"动手" five actions, all需要当轮明确授权（2026-11-06 user rule, dev-20261106-012）**: writing/editing files, changing the database, creating or editing a `sys_task` card, **changing a task's status**, and starting a process (agent, build, dispatch) are each an execution action. None of them may be inferred from a correction, a complaint, a design confirmation, or an earlier "可以" in a different context.

- **"登记" ≠ "派工"**: registering a card only writes the card. Dispatching (starting Codex/OpenClaw, or setting status=1 + assignee) needs its own explicit word (派 / 开工 / 执行).
- When the sentence is a correction or a clarification of the agent's understanding, answer only; ask "要我做吗" once and wait.
- Every message that performs any of the five actions must start with a line `依据：用户上一条说的"…"` quoting the authorization. If no such quote exists, the action is out of bounds.

## Service lifecycle — explicit user instruction required

- Never start, stop, restart, reload, kill, or replace a running service/process unless the user explicitly requests that exact lifecycle operation in the current request.
- An implementation, build, test, deploy-preparation, or E2E request does **not** authorize service lifecycle changes. Finish the code/build work, report that a restart is required, and let the user perform it.
- This applies to backend/frontend dev servers, OCR services, systemd units, containers, background processes, port occupants, and similar runtime operations.
- Read-only checks such as health requests, port inspection, process listing, and log reading remain allowed when relevant; they must not mutate runtime state.

## Status enums

- Before changing status-related UI or logic, search and reuse the existing enum under `jjx-web/src/enums/`.
- Status display, comparisons, filters, permissions, button visibility, and transitions must use named enum members. Numeric or string status literals are forbidden outside enum definitions, migrations, and dedicated test fixtures.
- Do not create page-local `STATUS_MAP`, `STATUS_NAMES`, or equivalent mappings when a domain enum exists.
- Run `npm run check:status-enums` and the relevant type/build validation after frontend status changes.
- Do not expand `scripts/status-magic-baseline.json` to admit new violations. Existing entries are migration debt and may only be removed.

## Inventory ledger rules (库存口径铁律 — full spec: `jjx-docs/standards/CONVENTIONS.md` §13)

- **流水是唯一真源**：`inventory_transaction` 只增不改（append-only）；纠错用反向/红冲单，禁止 UPDATE/DELETE 流水行。
- **余额是派生值**：`结存 = 累计入库 − 累计出库 ± 盘点调整`；`inventory_stock_item.quantity`/`inventory_stock.total_quantity` 一律由流水重算得出，必须可重算一致。
- **变动唯一入口**：只允许 `InventoryStockMutationService.applyDelta(stock, delta, transaction)`（强制带流水类型、不得为负）；禁止直接 UPDATE 批次/汇总数量；新增变动类型必须同步 `TransactionTypeEnum` 与 `transaction_type` 枚举。
- **单据不可改**：入库/出库单只能红冲，原始量永久保留（页面/报表必须同时给「收/发/结存」三栏，只给结存视为缺陷）。
- **批次可追溯**：批次 → 入库单（→供应商/来料检验）→ 出库单（→工单/销售单）→ 成品批次，`batch_no`/`source_*`/`lot_id` 不得省略。
- **Gate**：`npm run validate` → `check:stock:strict`（`scripts/check-stock-summary.sh --strict`）必须五项全 0（含 ④批次结存=流水派生结存、⑤有流水无批次行）；改了库存写入路径必须重跑。
- 批次表**不存**「累计入库/累计出库」列（避免第二真源），收/发由流水聚合。

## Query & JOIN rules (数据库查询规范 — full spec: `jjx-docs/standards/CONVENTIONS.md` §17)

- **归属**：写模型 SQL 只准在聚合根 Repository（可 JOIN 聚合内表，禁跨聚合 JOIN，返回领域对象）；读模型 SQL 只准在独立 `QueryMapper` / `ReadModel`（可 JOIN，返回 DTO/VO）。Service / Controller 不得出现多表 SQL（`@Select` 多表、XML 多表、`join` 关键字）。
- **JOIN 准入**：关联列有索引且类型 / collation 一致；驱动表经 `WHERE` 过滤后结果集可控；理由写明（聚合内加载 / 读模型展示）；禁止 `SELECT *` 参与 JOIN；`ON` / `WHERE` 禁止对关联字段做函数或隐式转换。
- **表数**：读模型单查询 JOIN ≤ 3 表（`FROM` 与每个 `JOIN` 各计 1 张）；超了改「主表单表 + 批量 IN 组装」或建 CQRS 宽表；报表 / 离线查询豁免时必须在 SQL 注释标注并写理由。
- **跨聚合**：单表查主聚合 → 收集 ID → 批量 `IN` 单表查 → 内存组装 DTO；禁止 `sales_order JOIN sys_user` 这类跨聚合拼接，也不得用 JOIN 掩盖 N+1。
- **AI 输出**：先声明写模型 / 读模型与 JOIN 理由（含索引），跨聚合一律走 IN，>3 表主动给拆分 / 宽表方案，返回类型不混用。

## Backup & document conventions

Full spec: `jjx-docs/standards/CONVENTIONS.md` — single source of truth.

Quick rules:
- **DB backup（2026-09-28 用户口径，覆盖此前的仓内/仓外/入库/索引要求）**: 只有三类需要备份——① 迁移/表结构变更 ② 清库 ③ 批量 UPDATE/DELETE 或脏数据订正；**任务登记、单行 status/remark、幂等配置/字典新增一律免备份**。备份放**仓库内** `jjx-docs/sql/backups/`（`JJX_BACKUP_DIR` 可覆盖），**由用户手工执行、只保留最新一份**（生成新份即删旧份，该目录内永远只有 1 份全库备份）。agent 与脚本**不再自动生成备份文件、不再维护 `backup-index.tsv`**，也不往仓库外放备份。全库导出**必须排除人事档案表 `hr_employee`**（仓库为公开，入库即永久留在 git 历史）。
- Migration scripts: `jjx-docs/sql/migrations/NN_<desc>.sql`（NN = `ops.schema.applied` 最大号与目录现存最大号的较大者 + 1）；已应用的迁移留在仓库内 `migrations/applied/`（由 `db-migrate.sh` 记账回查成功后同名归档），**是否执行过以目标库账本为准，不看文件是否在 `applied/`**。**历史缺失的迁移文件（66–255 共 187 个，历史 rm 事故）不恢复**，以账本为准；清单见 `jjx-docs/history/migration-file-gap-inventory-dev-20261014-010.md`。
- Analysis / test-plan / design reports: `jjx-docs/history/<topic>-dev-YYYYMMDD-NNN.md`, register in `history/INDEX.md`, UTF-8 BOM.
  → gate it with `npm run check:docs` (run from `jjx-web/`); it is part of `npm run validate`. Existing debt lives in `scripts/docs-baseline.json` and may only shrink (`--write-baseline` to narrow).
- 表级 guard 备份只在**批量/破坏性订正**前做（登记任务、改一行状态不做）：命名 `<表域>_<topic>_YYYYMMDD-HHmm.sql`、放 `jjx-docs/sql/backups/`、**只留最新一份**；不再维护 `backup-index.tsv`。
- Commit message: `type(scope): 中文描述（任务码 dev-YYYYMMDD-NNN）`; never mix unrelated files.
- **Task completion = auto-commit (2026-09-23 user rule, all agents)**: a finished task (code/scripts/docs, self-checks green) is **committed by its author without waiting for user approval**（**push 由用户执行**，见下一条）— the message must carry that task's code (hook-enforced) and contain only that task's files (no other session's WIP). **Right after the commit, set `sys_task.status=2` (待审核)** and record change list + commit hash + verification + leftovers in `remark`/`description`. Overrides only when the user explicitly says "don't commit / analysis only".
- **Push 由用户执行 (2026-12-05 user rule, all agents; 覆盖 CONVENTIONS §5「由执行者直接 commit + push」中的 push 部分)**: 任务完成并自检通过后，agent 只做本地 `git commit`，**不要 `git push`**，除非用户当次明确说“推/推送”。提交后在聊天报告与 `sys_task.remark` 里写「本地提交 <hash>，push 由用户执行」；推送失败、网络或 SSH 不通都不是阻塞项——不重试、不改远端配置、不找替代通道，等用户推送。
- NEVER `git reset --hard` / `git clean` / `git push -f`. Files under `jjx-docs/sql/` (except legacy `backups/`) and `jjx-docs/standards/` must not be deleted or moved. Legacy tracked backups may be removed only in an explicit cleanup task.
- Scratch/temp files: `/tmp` or repo `.tmp/` (gitignored), clean same day.
- **Git gates (hooks)**: run `bash scripts/install-hooks.sh` **once per clone** (sets `core.hooksPath=scripts/hooks`).
  `pre-commit` blocks: deletions/moves under `jjx-docs/sql/` except `backups/` and the same-name/unchanged `migrations/NN_x.sql → migrations/applied/NN_x.sql` archive move, deletions/moves under `jjx-docs/standards/`, and any expansion of `status-magic-baseline.json`. Backup cleanup is warned but allowed.
  `commit-msg` requires the task code `dev-YYYYMMDD-NNN` and verifies it really exists in `sys_task` (read-only check; fail-open when the DB is unreachable). Disable per clone: `git config jjx.requireTaskCode false` / `jjx.verifyTaskCode false`.
  `pre-push` runs the table baseline gate (`scripts/check-model-baseline.sh`, CONVENTIONS §15) and blocks a red result; fail-open when the DB is unreachable.
  Single-use bypass: `git commit --no-verify` / `git push --no-verify` — only when you have confirmed the consequences.

## Task pickup — set 进行中(1) + record time/operator (all agents; 2026-10-13 user rule)

- When you take a task, **before starting work** set it to **进行中 (status=1)** and record **when + who**:
  `UPDATE sys_task SET status=1, start_time=NOW(), assignee_name='<operator>', update_by='<operator>' WHERE task_code='dev-YYYYMMDD-NNN';`
- On completion set `status=2` (待审核) **and** `completed_time=NOW()`. Status transitions must be traceable (who started/finished, when).
- Full spec: `jjx-docs/standards/CONVENTIONS.md` §6.

## Task completion report format (all agents — full spec: `jjx-docs/standards/CONVENTIONS.md` §5)

Every task's closing report in chat uses this fixed 6-line template, line-by-line verifiable (task code + commit hash mandatory). The `改：N` line counts **business/source files only** — reports, `INDEX.md` lines, guideline/spec docs, auto-generated files (`components.d.ts` etc.), backups and migration SQL are excluded and listed separately (2026-10-12, dev-20261012-054). Keep the report terse: put background, reasoning, command output and per-file detail in `sys_task.remark` (≤500, else `description`) or a `jjx-docs/history/` doc — **not** in the report.

```text
任务码：dev-YYYYMMDD-NNN
提交：<hash>（本地提交；push 由用户执行）
改：<N 个源文件，一句话>
验：mvn / vue-tsc / check:docs / 基线 → 全过（没跑写未跑）
DB：<迁移NN / 表 / 权限>（无则写 无）
遗留：<一句话；无则写 无>
```

示例：
```text
任务码：dev-20261011-017
提交：8600503d（已 push）
改：1 个源文件（产品列表删「作业规范」行内动作）；另：迁移 267 + 表级 guard 备份 2 个非源文件
验：mvn / vue-tsc / check:docs / 基线 → 全过
DB：迁移 267 / sys_menu·sys_role_menu / 删 menu404+授权、405/406 重挂 407、补授 407 给 role16
遗留：工程/产品角色需重新登录刷新权限快照
```

Also for chat output (**unified 3-level numbering**, 2026-10-11): when listing options / checklists / hierarchy / steps, use level 1 `1）2）`, level 2 `A) B)`, level 3 `a) b)` — same symbol per level, no level skipping; numbering applies only to enumerations (options/steps), never to prose or conclusion sentences.

**Numbering must be stable across turns (2026-11-02, task dev-20261102-003, user rule).** The owner reads only the latest reply, so a decision must never depend on an earlier message:
- Section headers carry **no** numbering (no `一、二、三`, no `第X节`); use a plain short heading (`原因`, `方案`, `待你决定`). References in the text use the item **name** or its fixed number, never a section number — section numbers drift and the owner cannot follow them.
- Every reply ends with a `待你决定` list containing **all still-open items** in one place, each with a fixed number that is never renumbered: answered items keep their number and are marked 已定, new items are appended at the end.
- The owner may then answer with a single short line (e.g. `1B 2B 3A`); never require answering questions spread across several earlier messages.

## Frontend vs backend — decide before building (2026-11-02, task dev-20261102-005)

Before writing any new feature, decide where the logic belongs; do not add a backend field just to make a screen easier to render.

- **Frontend (default):** display-only derived values (totals, counts, page counts, diffs), interaction state and non-persisted toggles (print options, per-cell font size, drafts), and list sorting/filtering/paging — compute them from the API payload the screen already receives.
- **Backend:** anything persisted, cross-client consistent or audited (state-machine transitions, permissions, stock ledger, money/tax, uniqueness checks), transactional writes, cross-table validation, large aggregations (never pull a whole table to the client), and rules where a mistake costs money (balances, lots, cost).
- **One implementation per rule:** never compute the same value in both layers. Pick the layer, and say so in the commit/remark so the next agent does not add the second copy.
- **Unsure:** ask the owner one short question with a recommendation before coding — do not guess.

## 功能操作入口（2026-12-16 用户规则）

功能/写操作（发送、回签、审核、编辑、删除、确认等）的入口只放在列表行操作、页面工具栏，或从这些入口打开的弹窗/表单里；详情页、详情抽屉、只读弹窗只展示信息，不新增写操作入口。例外必须由用户当次明确批准。完整规则见 `jjx-docs/standards/CONVENTIONS.md` §18。

## Shared components first（公共组件优先，2026-12-08 user rule，dev-20261208-145）

- 写任何表单控件前先查 `jjx-web/src/components/`：人员选择用 `system/UserSelect`（远程搜用户名/昵称、按 ID 回显），附件用 `AttachmentUploader`，多执行人选人用 `OperatorPicker`，产品分类用 `ProductCategorySelect`，状态/枚举用 `StatusSelect`/`EnumSelect`。已有现成组件却自拼，不算“实现”，算缺陷。
- 禁止在页面里自拼 `el-select` + 全量接口拉列表来代替公共选择器（已踩过：自拼用户下拉、标签取不存在的 `realName`，界面显示成用户 ID）。显示名统一按组件口径 `nickName || userName`。
- 公共组件不够用就扩展它并补用例，不允许在页面里复制一份；确实要新建时，在提交说明和任务 remark 里写明为什么不能用现成的。
- 提交前 grep 一遍 `jjx-web/src/components/` 确认没有重复造轮子；同类控件第二次出现时，先抽成公共组件再用。

## Tool failure and recovery rules

- `sys_task.remark` is `varchar(500)`: check `CHAR_LENGTH` before writing and query it again afterward. Never suppress database errors with `2>/dev/null` or an empty catch.
- `git checkout -- <file>` restores from the index, not necessarily `HEAD`. To restore explicitly from `HEAD`, use `git checkout HEAD -- <file>` or `git restore --source=HEAD --staged --worktree <file>`, after confirming the file has no one else's work.

## Proposals do not override user rules

- An agent proposal, even when approved for implementation, does not silently replace an earlier explicit user rule. Before changing `jjx-docs/standards/CONVENTIONS.md` or another policy source, inspect the rule's history and state any conflict with the existing user rule explicitly for approval.

## 构建与验收资源规矩（2026-12-09 用户定；dev-20261209-022）

2026-12-09 下午多会话同时构建 + 一次全量 vitest + 全项目 vue-tsc 叠加，WSL 被压到 load≈95 并失联（`0x8007274c`）。以下规矩对所有 agent 生效。

- **构建串行**：同一台机器同一时刻只允许一个 Maven 构建；`vitest` 与 `mvn` 不并发。构建命令包一层锁：`flock /tmp/jjx-build.lock bash -c '...'`，让并发进程排队而不是抢内存。
- **自检 / 验收只跑定向**：`mvn -o test -Dtest=<类名>`、`npx vitest run <具体路径>`。禁止在自检或验收里随手跑全量；全量只在一个明确窗口里由一个人跑一次。
- **跑前看负载**：`uptime` 的 load 超过核数×1.5，或 `free -g` 可用内存低于 2G 时，不开构建。
- **`vue-tsc` 不并发**：全项目类型检查接近一次编译成本，只在改动共享组件 / 类型时跑，且排在最后单独跑。
- **Maven 小堆、别 clean**：`MAVEN_OPTS='-Xmx768m' mvn -o ...`；避免 `mvn clean` 触发全量重编译。
- **崩了先重启 WSL**：`wsl --shutdown` 清掉残留 java / node 进程再进。2026-12-09 已按用户确认在 `.wslconfig` 设 `memory=12GB`、`processors=8`、`swap=8GB`（改后需 `wsl --shutdown` 生效）；即便有了硬上限，上面这些软约束仍是第一道防线。
