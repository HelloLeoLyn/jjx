# 库位标准建位受控与校验 — 完成报告（dev-20261213-016）

任务码：dev-20261213-016（sys_task 4717）
执行者：loc-standard
日期：2026-12-13
任务书：jjx-docs/task-docs/dev-20261213-016-plan.md

## 结论

仓库/库位维护页只能按「区-架-层-格」段生成标准名称与编码，非标准写法（临时位除外）在新建、编辑、导入和直连接口统一被拒；区/架/层节点在新建末级格时由服务端自动补齐；批量生成一次建格并复用父节点。004 的分层、末级存货、容量可选、停用前清空规则保留；106 条存量库位未改。

## 口径落地

1）标准名：`^[A-Z]区(-(\d{2})架(-(\d{2})层(-(\d{2})格)?)?)?$`，分区 `F区`、架 `F区-01架`、层 `F区-01架-03层`、格 `F区-01架-03层-02格`；缺段段值为 `00`。
2）标准码：`^[RFSKDWM][A-Z](-R(\d{2})(L(\d{2})(B(\d{2}))?)?)?$`，首字母取仓库 `inventory_warehouse.code_prefix`（F成品/R原料/K油墨/S半成品/D刀模/M菲林/W网版），第二位为区；格码示例 `RF-R01L03B02`。
3）临时位：类型 `temp`，名称 ≤20 字且不含 `|`，编码 `<前缀>T-0001` 顺序取号；必须是一级位置、不能有下级。
4）自动补节点：保存末级/中间节点时按段递归找或建父节点，已存在则复用（不重复建）。
5）同一校验：Controller `add/update` 先由 `LocationHierarchyPolicy` 组段并核对名称/编码，`LocationHierarchyService.saveNode` 再统一校验；导入走同一 `saveNode`。伪造 `locationCode` 或用非标 `locationName` 直连 POST 在写库前抛出业务异常（仓库统一错误响应，`Result.code` 非 0；非 HTTP 400，见遗留）。
6）批量生成：`POST /inventory/storage-location/generate`，参数 区/架/层 + 格号区间，已存在的格跳过。
7）编辑兼容：存量非标名称在「名称/编码未变」的编辑（状态、容量、备注等）下放行；一旦改名/改码即按标准校验，且有下级的位置禁止改段。临时位以外的名称不允许自定义。
8）子位细分：子位名称/编码改由父节点标准段生成（`LocationSubdivisionDialog` 传入的名称不再采用），因此非标准父节点不能细分（旧版 106 条位置由 dev-20261213-018 清理后重建）。

## 验收（a-e）

a）建 `F区/01架/03层/02格` → 名称 `F区-01架-03层-02格`、编码 `RF-R01L03B02`，`RF`/`RF-R01`/`RF-R01L03` 三个父节点自动存在且父子关系正确 — `LocationStandardNamingMysqlTest.standardLeafGeneratesNameCodeAndAutoCreatesParents` 通过。
b）手填 `F区架一，三层-2格`、伪造 `RF-XXX`、错误前缀 `FF` 全部 `BusinessException`，库位 0 行 — `rejectsNonStandardNameAndForgedCode` 通过。
c）临时位「印刷室」→ `RT-0001`，第二个「打包区」→ `RT-0002`；名称超 20 字、含 `|`、伪造临时位编码均被拒 — `tempLocationUsesIndependentCodeChannel` 通过。
d）批量生成 区F/架01/层03、格 1–20 → 一次 20 条，父节点各 1 条；再次生成 0 条且不新增 — `batchGenerateCreatesCellsAndReusesParents` 通过。
e）反例：直接调用 Controller `add`（等价 POST）提交伪造编码/非标名称/非两位段 → 全部拒绝且 0 行 — `directControllerPostRejectsForgedCodeAndName` 通过。

## 验证命令与结果

1）后端定向：`JJX_TEST_MYSQL=1 mvn -o test -Dtest='LocationStandardNamingMysqlTest,LocationHierarchyMysqlTest'` → Tests run: 19, Failures: 0, Errors: 0（新增 7 + 004 回归 12）。
2）后端编译：`MAVEN_OPTS='-Xmx768m' mvn -o compile -DskipTests` → BUILD SUCCESS（改动的 8 个源文件强制重编译）。
3）前端定向：`npx vitest run src/views/inventory/warehouse/__tests__/locationHierarchy.spec.ts` → 5/5 通过。
4）类型检查：`npx vue-tsc --noEmit` → 仅 1 个既有错误 `src/components/product/ProductSpecDrawer.vue`（dev-20261213-001 引入，工作区未修改，与本任务无关）；本任务文件 0 错误。
5）串行：以上构建均包在 `flock /tmp/jjx-build.lock`，未并发 Maven；vue-tsc 单独最后跑。
6）页面运行态未验证（未启停服务，未开浏览器点击）。
7）`npm run check:status-enums` 当前为红：基线里 `WarehouseSelector.vue` 的 `w.status === 1` 已被 dev-20261213-020（提交 efd15b45，读取仓库接口改造）删除，基线行未同步；与本任务无关，需 020 侧或独立清理卡收缩基线。
8）`npm run check:docs` 通过（task-docs/INDEX.md 已登记本报告）。

## 数据库

1）迁移 `508_location_standard_naming.sql`：`inventory_warehouse` 增 `code_prefix char(1)`，并回填现有 7 仓（WH01→F、WH02→R、WH-INK→K、WH03→S、WH-DM→D、WH-FL→M、WH-W→W）。经 `scripts/db-migrate.sh` 执行并记账，已归档到 `migrations/applied/`；账本 `ops.schema.applied` 含 508，`ops.schema.version` 现为 509（期间 dev-20261213-017 先记了 509）。
2）编号说明：任务书原定 507，开工核对时 `507_ink_stock_route_name.sql` 已被 dev-20261213-019 在制占用，按「占用则顺延」改用 508；dev-20261213-017 的 slot_no 实际占 509，dev-20261213-018 若按原计划用 509 需再顺延为 510，请派工方回写。
3）未新增业务表；未改 106 条存量库位、库存批次与流水（测试 `AfterAll` 指纹比对通过）。

## 遗留

1）非标名称/编码的直连写入返回的是仓库统一业务错误（HTTP 200 + code≠0），不是字面 HTTP 400；若必须字面 400，需改全局异常映射，另卡。
2）`LocationSubdivisionDialog` 的「新位置名称/编码」输入框仍可编辑，但服务端已按标准段覆盖，UI 后续应改为只读预览并提示段名（该组件不在本卡白名单）。
3）旧版 106 条非标位置不能细分、不能在其下新增，需 dev-20261213-018 清理后按标准重建。
4）浏览器运行态与后端重启验证由用户在部署窗口执行。
