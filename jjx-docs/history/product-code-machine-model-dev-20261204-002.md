# 产品编码带横线规则与机种号字段交付记录

任务码：dev-20261204-002；执行者：Codex；2026-12-04。

## 目标与边界

产品编码统一为 `简称-序号-结构4位`；机种号是前两段，由服务端保存时派生并以数据库唯一索引兜底。新建表单只做只读预览，不接受客户端指定机种号。未改状态枚举，未启停服务，未执行迁移。

用户任务卡授权代码、迁移脚本、测试及本报告；追加同意 ProductVo 与公共产品类型文件。实际公共类型路径为 `jjx-web/src/types/product/index.ts`。前端 BOM/路线表单属于 views/product 白名单。

## 前置证据与数据库变化

认领前 `git status --short` 输出为空，白名单无他人在制改动；CAS 认领影响行数 1，status=1、start_time 与 Codex 已写入。

首次只读查询使用 jjx_ro：product 共 1 行，ID=1、编码 `YL1025PWOO`、名称 `YL-208ND`；product_code 为 varchar(50)，uk_product_code 唯一索引已存在，无 machine_model。

清库前下游样本：BOM 9/10 属于产品1，编码均为 `YL1025PWOO-BOM`，版本 V1.0/V1.1；路线1为 `YL1025PWOO-ROUTING`、V1.0；实例0行；工单1的 bom_id/bom_code/routing_id/routing_code 均 NULL。迁移账本最大436、目录最大436，所以本任务取437。

执行期间发现其他会话修改备份日志、删除旧备份并生成新备份；未触碰、还原、暂存这些文件。随后只读查询 product/BOM/路线/实例均为空，与首次数据不同，因此首次样本只能作为清库前证据。清库与备份均非本任务执行。

## 实现

前后端统一新编码；反解支持新格式、历史无横线及历史简称后单横线格式，按合法结构位校验。nextSerial 同时识别两种历史格式与新格式，隔离相似客户前缀。1～3位序号补零到3位，4位保留。

ProductServiceImpl 的新增、编辑和自动建档派生 machineModel，拒绝新建无法解析的编码；保持无法解析且未变动的历史编码，不猜机种号。相同机种号即使结构位不同也拒绝，并提示占用产品编码与名称；保存时忽略客户端机种号。编辑机种号随编码重算。唯一索引并发失败转换为业务提示并尝试回查占用产品。

Product 实体、ProductVo、分页投影与公共 TS 类型接通 machineModel；列表显示服务端持久值，产品表单显示只读预览。后端 ProductCodeGenerator 的下游方法规范化产品编码，处理版本参数自带 V，避免 VV1.0；BOM/路线表单默认编码同步改为 BOM-{产品编码}-V{版本}/ROUTE-{产品编码}-V{版本}，版本变化时只更新仍沿用默认规则的编码。

新增唯一性查询属于写模型，ProductMapper 单表查 product，无 JOIN。分页 Mapper 本来存在 product/category/BOM/route 四表历史查询；本次仅增加 p.machine_model 投影，无新增 JOIN 或重构范围扩张。

## 生成与解析点审计清单

执行全仓源码搜索，组合 productCode/product_code/bomCode/routingCode/instanceCode 与 split、substring、substr、startsWith、match、Pattern.compile；并搜索 BOM-/ROUTE-/INST- 生成点和反向解析点。

| 位置 | 已核实行为与处置 |
|---|---|
| composables/useProductCode.ts | compose/parse/normalizeSerial 同改；保留历史格式输入测试 |
| ProductServiceImpl.fillProductCodeIfAbsent / normalizeSerial / ensureDraftProductWithSpec | 后端自动拼码、手填序号与自动建档接入规范化及唯一性 |
| ProductCodeServiceImpl.nextSerial | 正则允许横线，新旧格式都参与最大号 |
| ProductCodeGenerator.parseProductCode / validateProductCode | 新结构码优先完整匹配；原 PROD/分类日期解析作为历史分支保留 |
| ProductCodeGenerator.generateBomCode / generateRouteCode / generateInstanceCode | 保留整个新产品编码，实例订单后缀不按横线拆段；版本去掉单个前导V |
| ProductController 遗留编码接口 | 遗留 /product/product-code/{categoryId} 保留；源码未发现前端调用此旧路由 |
| views/product/bom/components/BomFormDialog.vue | 直接生成旧 -BOM 后缀的实际入口已改默认规则与版本联动 |
| views/product/route/components/RouteFormDialog.vue | 直接生成旧 -ROUTING 后缀的实际入口已改默认规则与版本联动 |
| views/product/list/components/ProductFormContent.vue | 编辑反解与表单校验均走公共 parseProductCode，新旧输入均可回显；旧编码输入测试保留 |
| components/Selector/ProductSelector.vue | 展示产品名与完整编码，不按横线切段；无需修改 |
| system/service/FileBackupService.java | 目录名按左括号拆分，不按横线拆；历史附件路径不重命名 |
| views/engineering/resource/index.vue refs | 按 || 和冒号拆资源引用，不按横线拆产品编码 |
| engineering/archive/EngineeringArchiveImportService.java | 历史档案生成 BOM-{code}，未发现依赖横线段数的解析；档案导入原文不迁移 |
| sales/service/impl/SampleOrderServiceImpl.java | 样品BOM用 BOM-{完整产品编码}-SAMPLE，无固定横线解析；不改样品专用规则 |
| ProductInstanceServiceImpl / ProductInstanceController / views/product/instance | 实例按完整编码取值和查重，无按横线取产品号；既有页面含模拟数据，不宣称完成运行态实例建档验收 |
| BomPrintPreview / ProductSpecPreview / product API export | 直接使用产品编码值或完整字符串参数，未发现固定横线段数解析；实际打印、导出、二维码未验证 |

BOM-/ROUTE-/INST- 全仓命中中未发现依赖固定横线位置的下游产品码解析。后端 ProductCodeGenerator 的下游生成方法目前未搜到其他生产源码调用；所以同时修正实际前端表单入口，未把仅修改工具方法作为实际流程接入证据。

## 迁移437

`jjx-docs/sql/migrations/437_product_code_machine_model.sql` 增 machine_model varchar(50) NULL、显式 utf8mb4_unicode_ci、唯一索引 uk_machine_model。

迁移先构建临时映射并检查无法解析产品、机种号冲突、下游孤儿、下游目标冲突、50字符长度、实例前缀格式、缺失BOM/路线ID的工单；问题行输出后 SIGNAL，停止迁移。BOM/路线按版本重生成；实例仅替换明确 INST-{原产品码}- 前缀，完整保留订单与序号后缀。DML 在事务中执行；DDL 隐式提交，所以失败可能留下字段/索引，不自动重试。幂等分支保留已存在字段/索引，转换后编码再次转换保持不变；真实执行和重执行未验证。

同步引用：engineering_film、engineering_routing、production_order、quality_lot/ncr/scrap_order、sales_delivery_item/inquiry/order_product/quotation_item/return_item/sample_order、sys_attachment.customer_product_code、sys_attachment_ref.product_code；只精确替换映射匹配的标识列。工单 BOM/路线按关联ID映射，避免旧同码不同版本误配。历史导入原文、JSON业务快照、审计、附件物理路径和库存流水不改。

离线迁移每个更新最多业务表+临时映射两表，映射主键/old_code 有索引，字符串显式同collation。已只读核实目标列均为 utf8mb4_unicode_ci，新产品码最长13位，未超过最短引用列 sales_order_product.product_code 的20位。

只读预演通过：脚本 BEGIN READ ONLY 区段在真实库执行；通过 db-migrate.sh 不加 --yes 预览，输出待执行437，未执行SQL/记账/归档。真实库后续为空，因此另用只读CTE样本验证相同转换表达式：

- YL1025PWOO → YL-1025-PWOO / YL-1025。
- BOM9/10 → BOM-YL-1025-PWOO-V1.0 / V1.1，无冲突。
- 路线1 → ROUTE-YL-1025-PWOO-V1.0，无冲突。
- INST-YL1025PWOO-SO-001-003 → INST-YL-1025-PWOO-SO-001-003，保留后缀。
- YL1025PWOO 与 YL-1025-MEOO 的 machine_model 分区计数为2，识别冲突。

这些是只读SQL表达式证据，不是存储过程执行、事务回滚或真实迁移验收。

执行需用户另行授权并提供符合规则的手工备份，使用唯一入口：

```bash
bash scripts/db-migrate.sh 437_product_code_machine_model.sql --yes --task dev-20261204-002 --backup <用户手工备份.sql>
```

部署新后端前必须先迁移字段；本任务没有运行新后端。迁移后需回查产品/下游样本、唯一索引及 collation 严格检查，运行态服务操作由用户按规则处理。

## 验证与限制

- 后端：`MAVEN_OPTS=-Xmx768m timeout 180 mvn -q test -Dtest=ProductServiceImplTest,ProductCodeServiceTest -DargLine=-Xmx512m`，jjx-server 内执行，8个用例通过，退出0。
- 前端：1GB cgroup/120秒上限 `npx vitest run useProductCode ProductFormContent bomFormManufacturing routeCopyDefault`，4文件45用例通过，退出0。
- `npx vue-tsc --noEmit`：3GB cgroup、Node堆2560MB、180秒上限，通过退出0。首次1GB堆不足失败，后提高限额重跑；后续补齐BOM可选版本类型并复跑通过。
- `node scripts/check-migration-collation.mjs`：通过。
- `bash scripts/check-model-baseline.sh`：通过，既有表告警保留，没有扩基线。
- `git diff --check`：通过。
- 文档门禁结果随提交前自查登记到任务备注。

后端单测使用 mock Mapper，不证明真实库唯一索引并发行为。迁移未执行、存量未迁移；迁移后SQL回查、存储过程实际运行/幂等/冲突回滚、浏览器打印/导出/二维码、真实并发写入均未验证。无启停服务，无自行备份，无修改他人清库产物。
