# 刀模数据重建与机种关联导入交付记录

任务码：dev-20261204-003；执行者Codex；2026-12-04。

## 结果

清空旧刀模12134条，导入6407条物理刀模、7815条机种关联；编号连续 DM-000001～DM-006407，唯一编号6407个。报废985条、可用5422条，其他状态0。

AD-005、AD-010共同关联 DM-000005；最终6407条主行的 detail/quantity/stock_in_date/location/remark/status 和全部7815条机种→刀模映射逐条比对最终规划，通过。非空原文首尾空白及数值备注0也一致，637个错误机种全部不在导入关联中。

最终产品库有1条：YL-1025-PWOO / machine_model YL-1025；对应1条关联 product_id=1，其余7814条product_id为空。执行初期产品库为空，其他会话在执行期间恢复产品；以最终只读回查为准，不能沿用“全部为空”的初始快照。

导入后 usage=0、刀模附件=0、附件引用=0、关联孤儿=0。错误637条、告警7条、空机种号跳过687行，完整可追溯清单见 [导入问题清单](die-register-import-issues-dev-20261204-003.md)。

## 授权与卡面修正

用户任务卡明确清旧刀模不新增备份，后补“授权”执行前置437并继续003；后又确认“错误组暂不导入，其余组继续”。本任务复用 engineering_resource_product_rel，不创建 engineering_die_product；原登记卡的新建表描述作废。

清旧动作前再次核对12134条与usage/附件/引用/关联/维护均0；先置空 predecessor_id，再DELETE，未TRUNCATE，未禁用外键。未生成新备份；schema与数据迁移入口校验本机已有手工备份 jjx_erp_db_backup_20261204-1125.sql（排除hr_employee，SHA256=2a94fba727f045aa8a48f17d552b1949f07379f7a3b385dc99b7ae0b2815a05d）。备份目录其他会话的日志/删除/新文件未触碰、未提交。

本任务的未执行数值备注补丁与另一个任务发生442编号冲突；用户明确允许修正本任务未执行迁移编号，改为443后执行，没有移动他人文件或执行其迁移。

## 代码与数据模型

EngineeringResourceService/Controller保留标准模板导入，另增 /engineering/resources/dies/import-register 预演/确认入口。新增DieRegisterPlanner纯解析规划、ImportService事务写入、ModelRepository写模型、ModelQuery读模型、MigrationWriter与离线Command。

写模型只操作单表；读模型跨聚合按单表批量IN组装，不跨聚合JOIN。列表/导出不再靠JOIN产品过滤关联，因此未建产品档案的机种能展示。列表有机种号、刀模详情，关键字可搜机种号。表单关联改为可创建机种号，刀模编号在新建/重做时自动分配DM编号；原编号只读。按产品反查还会匹配 machine_model，即使当初product_id为空，后续建立产品仍能找到刀模。

关联表product_id可空，新增machine_model和唯一键(resource_type,resource_id,machine_model)，并加(machine_model,resource_type,is_active)索引；保留原product唯一键以兼容其他资源。未新增任何表，未改库存逻辑与状态枚举。

读模型EXPLAIN：resource_id小批量查询type=range、key=uk_resource_product、估算2行；机种号AD-010反查type=ref、key=idx_resource_machine、估算1行。无新增跨聚合JOIN。借用展示批量读取usage，复用BORROWED/return_time谓词，避免N+1或重复展开刀模。

## 解析与清洗

9142数据行，8455非空机种号，去重后8450机种；GF-702、LT-001各重复一次，周期码重复3次，保留最后一行并给5条覆盖告警。687行空机种号全部列行号跳过。

共用目标统一大写，支持共用SF-001/009等省略前缀；括号备注不当机种号，明确的多个共用目标按并查集归组。DFS识别有向环；目标失败、数量/日期异常、组内多条非共用主行时整组不导入，并为组内每个原始行提供错误记录。用户已定此处理，不猜主行。纯共用行只贡献关联，主行提供数量、日期、位置、备注及详情；无原始行目标按原文建立占位。

来源缺行目标包含LJ-OO3、GF-94，均不猜成近似编号；GF-94组无主行，主字段留空。详情包含“报废”才标报废，其余可用；标准模板原先状态映射保持原实现。刀模明细拼到detail末尾“明细：…”。

## 迁移与失败恢复记录

- 前置437：首次失败来自文件头注释被预演SQL误替换，未执行DDL；修复提交346102c1后，核查并通过--retry执行、记账、归档。字段machine_model及唯一索引到位。归档保留同名原内容，未绕过钩子。
- 438：engineering_die.detail、关联machine_model/product_id可空及索引，已执行归档。
- 439：由同一Java规划固化6407组数据，先核对所有依赖，再在一个事务内DELETE旧数据、导入及校验数量，已执行归档。不是在服务外另写一套共享判定。脚本内载荷是本任务输入快照，未来不得脱离前置条件盲目重建。
- 441：补齐非空原文首尾空白；首次比较因连接collation与字段冲突失败，异常处理ROLLBACK，核实旧值后改逐字节比较，通过--retry恢复。该对照脚本曾把一条数值备注0误当空，后由443恢复。
- 443：恢复Excel2631行/DM-002055的数值备注“0”，已执行归档。最终逐字段完整核对无差异。

439采用严格前置条件，不支持盲目重复清空；相同输入的规划确定、schema438幂等，已在隔离MySQL验证生成的数据迁移成功及破坏性重复重建被拒绝。未改他人440/442迁移，是否应用以库账本为准。

## 执行与验证

来源 `/mnt/c/Users/Administrator/Desktop/刀模存放登记表1.xlsx`，SHA256：6874578c1f527ece2b1632781ef231e1d3bba6987799bef28ba5c2eea1c33c7f。

```bash
# 只读规划；--emit-sql仅写迁移文件，绝不连接数据库。类路径由Maven dependency:build-classpath生成。
java -Xmx512m -cp <classes:dependencies> com.jjx.engineering.service.DieRegisterImportCommand --file <xlsx>
java -Xmx512m -cp <classes:dependencies> com.jjx.engineering.service.DieRegisterImportCommand --file <xlsx> --emit-sql <迁移SQL> --expected-old-count 12134
# 执行必须使用唯一迁移入口；本次已执行，勿重跑。
bash scripts/db-migrate.sh <NN_file.sql> --yes --task dev-20261204-003 --backup <已核验手工备份.sql>
```

后端：JJX_DIE_MYSQL_TEST=1，MAVEN_OPTS=-Xmx768m、测试堆512MB、240秒上限；运行DieRegisterPlannerTest、DieRegisterImportServiceTest、DieRegisterMysqlTest、EngineeringDieListTest、EngineeringDieUsageServiceTest，共32用例通过。包括真实随机独立MySQL schema的清空/关联/回滚、后建产品反查、标准模板upsert不变、生成迁移执行与重复拒绝；测试结束DROP测试schema，不写正式业务测试行。

首次在共享工作区执行的对应测试已通过31例；最终增补原文/数字0读取回归时，别的会话正在修改库存Transfer接口，使全局编译报confirmOut/confirmIn签名不匹配。没有修他人文件；使用/tmp隔离的HEAD源码加本任务白名单文件编译和运行32例，通过。最终校验后清理本任务临时副本；此结果只证明隔离后的本任务源码，不宣称其他会话WIP已通过。

前端：资源页4文件16用例通过，含新入口先预演再确认、错误/告警/跳过可见、空product_id关联回显保存；vue-tsc --noEmit通过（3GB cgroup、Node堆2560MB、180秒）；check:status-enums通过，新增违规0。测试cgroup 1GB/120秒。

真实库：最终6407条字段逐一与最终原文规划相同（包括数值0、首尾空白），7815条映射及产品匹配逐一相同，637错误机种均未混入；编号最小DM-000001、最大DM-006407、唯一数6407。usage/附件/引用/关联孤儿全0。

collation严格检查漂移0；迁移字符集静态门禁通过；表数基线通过；git diff --check通过。文档门禁提交前运行。

未启停/重启服务，未部署新运行实例。浏览器真实上传/保存/导出未验证，当前运行服务是否加载本提交未验证；需部署新版本后复核。637个错误机种按用户决定待订正后另行处理，不自行补猜。


## 图片补导更正

此前逐字段核对仅覆盖文字单元格，不包含嵌入图片；详情原文完整不应被理解为图片已导入。用户发现后已要求补导：新增4955条原图/预览附件及正式引用，覆盖2422刀模；134个原表图片对象单独打包，详情见[图片补导记录](die-register-images-dev-20261204-003.md)。本文附件0的数据是文字重建阶段快照，不是补图后的当前状态。
