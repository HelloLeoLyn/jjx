# history/ 索引（历史快照层 · 158 篇 md；总数以 `node scripts/check-docs.mjs` 输出为准，2026-09-29 校正）

> ⚠️ 本页是**历史快照清单**（实施记录 / 方案 / 分析 / 核查），按日期倒序，**不保证反映当前实现**。
> 想知道"某模块现在是什么样" → 看 `jjx-docs/modules/<模块>.md`；入口导航见 `jjx-docs/README.md`。
> 2026-09-14 目录改名：`analysis/` → `history/`（dev-20260914-004），文件与登记关系未变。
> 2026-09-10 校对：表头原写"90 篇，2026-09-03 生成"，实际 122 篇、登记 122 条（2026-09-10 补登记 20 篇）。

生成：python3 遍历 history/*.md 取文件名日期 + 首个 # 标题。增删文件后重新生成。

@@
| 日期 | 文件 | 标题 |
|---|---|---|
| 2026-12-13 (dev-20261213-019) | ink-stock-route-dev-20261213-019.md | 油墨库存Stock路由重名404：单行配置补InkStock，浏览器双库存入口及页签通过；507仅文件 |
| 2026-12-13 (dev-20261213-013) | ink-management-program-dev-20261213-013.md | 油墨管理方案收尾：任务链与提交、菜单权限、迁移 499/500/501/503/505/506、账本与需求口径、四条主流程、运行态走查（需求接口因旧包未验）与遗留 |
| 2026-12-13 (dev-20261213-008) | ink-demand-dev-20261213-008.md | 油墨需求、缺口/预占、真实领用与备货入库分配；同步入库/工单取消通知，迁移505仅写未执行 |
| 2026-12-13 (dev-20261213-012) | order-handover-test-fixtures-dev-20261213-012.md | 订单交接/工程任务测试数据与账号：7 个测试账号、TEST-QA-WAIVE 专用角色、TEST-V1 规范、5 张 TEST 订单；仅准备未执行 |
| 2026-12-13 (dev-20261213-011) | order-handover-testcases-dev-20261213-011.md | 订单交接、工程任务与确认书全链路可执行测试用例：53条、P0 29条、负例25条；仅编写未执行，运行态待后续卡验证 |
| 2026-12-13 (dev-20261213-006) | ink-location-dev-20261213-006.md | 油墨受控位置、占用投影、移库审计与空位看板；迁移501只写未执行 |
| 2026-12-13 (dev-20261213-003) | order-handover-confirmation-dev-20261213-003.md | 订单交接确认：商务不再被工程资料阻断、迁移502 need_sample/交接说明、审核后自动打样可重试；运行态待验 |
| 2026-12-13 (dev-20261213-005) | ink-color-archive-dev-20261213-005.md | 色号档案与参考查色双页签、只选启用档案及调墨后端门禁，迁移500待执行 |
| 2026-12-13 (dev-20261213-002) | engineering-work-item-dev-20261213-002.md | 工程工作项：SPEC_PREP 产品级/DRAWING 明细级、迁移498替换旧出图任务、发布后复评关闭；运行态待验 |
| 2026-12-13 (dev-20261213-001) | engineering-work-spec-maindata-dev-20261213-001.md | 工程作业规范收口为工程域主数据：菜单 407 改名移工程管理、权限统一 engineering:work-spec:*、迁移 497；运行态待复验 |
| 2026-12-13 (dev-20261212-018) | order-customer-receipt-dev-20261212-018.md | 销售订单客户回签、确认书版本归档与生产计划门禁；运行态正例待验 |
| 2026-12-13 (dev-20261212-017) | order-confirmation-workbench-dev-20261212-017.md | 销售订单确认书工作台与不可覆盖的冻结打印版本 |
| 2026-12-12 (dev-20261212-016) | order-drawing-task-dev-20261212-016.md | 工程确认图需求任务与工厂图片归属闭环：审核通过按新出图派任务、工厂图锁定明细回写齐套、错单错产品防护与催办/撤回/失效重开 |
| 2026-12-12 (dev-20261212-015) | order-confirmation-integration-dev-20261212-015.md | 销售订单审核接入确认图适用性：草稿申报、提交/审核门禁、逐明细结论与免确认特批权限 |
| 2026-12-12 (dev-20261212-014) | order-confirmation-basis-dev-20261212-014.md | 销售订单确认子流程领域模型、工程指纹、历史确认基准及图片版本快照 |
| 2026-12-05 (dev-20261205-022) | die-product-binding-dev-20261205-022.md | 刀模必须关联已建档产品：新建硬校验、存量手动关联接口与履历、有效口径与领用拦截；刀模页有效列/筛选、选产品、关联产品弹窗 |
| 2026-12-05 (dev-20261205-005) | die-machine-model-relation-restore-dev-20261205-005.md | 刀模机种关联被清理脚本清空：按 12-04 备份精确回填 7815 条，并把 DIE 关联移出 TRUNCATE、补只读视图与体检 |
| 2026-12-05 (dev-20261205-004) | bom-unlinked-row-red-dev-20261205-004.md | BOM 未关联物料整行标红：快速模式导入/手工原文行整行红，生产BOM投入草稿与生产BOM窗口同样处理；只提示不改保存规则 |
| 2026-12-05 (dev-20261205-002) | warehouse-remark-field-dev-20261205-002.md | 仓库管理保存补 remark 字段：两个 DTO + VO 与实体/表对齐，修复新增/修改 400，列表可回显备注 |
| 2026-12-05 (dev-20261205-001) | route-plate-position-compare-off-dev-20261205-001.md | 工艺路线保存不再比较网版版位：网版 position 是印刷位置自由文本，去掉与工序结构的比较；样式覆盖/目数/张力保留 |
| 2026-12-04 (dev-20261204-014) | attachment-type-tree-dev-20261204-014.md | 公共附件类型改自引用树：6 类/58 类型/301 来源迁移零差异，字典页去特判，独立树形维护页；迁移与重启待执行 |
| 2026-12-04 (dev-20261018-015) | sales-order-acceptance-dev-20261018-015.md | 销售订单对齐报价管理验收：3 前端 spec + 2 后端 parity 用例对齐当前代码，40/40 与 35/35 全绿；样品转量产交期已回填到明细，产品附件弹窗入口待决策 |
| 2026-12-04 (dev-20261204-003) | die-register-images-dev-20261204-003.md | 刀模图片补导：原图及PNG4955附件/引用、覆盖2422刀模、134对象单独打包 |
| 2026-12-04 (dev-20261204-003) | die-register-rebuild-dev-20261204-003.md | 刀模重建：清旧12134、导入6407组/7815关联、637错误机种暂不导入 |
| 2026-12-04 (dev-20261204-003) | die-register-import-issues-dev-20261204-003.md | 刀模导入全量错误、告警及空机种号行号清单 |
| 2026-12-04 (dev-20261204-005) | print-legacy-entry-unify-dev-20261204-005.md | 旧印刷模型前端入口统一收口：网版作业去覆盖图案/开工找版、旧菲林三页改跳转、删旧 API 与死组件；vue-tsc 与定向测试通过，运行态未验 |
| 2026-12-04 (dev-20261204-002) | product-code-machine-model-dev-20261204-002.md | 产品编码带横线规则与机种号字段：代码、迁移437、解析审计与验证；迁移未执行 |
| 2026-12-03 (dev-20261203-027) | film-copy-lifecycle-dev-20261203-027.md | 菲林片从申请建档：固定片号逐片回片/取消、母子拆片及追加履历，迁移435兼容待回申请，事务/并发与页面回归 |
| 2026-12-03 (dev-20261202-017) | style-disable-impact-repair-dev-20261202-017.md | 样式停用影响确认缺口补齐：通用提供者、幂等、路线保持/换绑、新业务限制、批次审计迁移434及定向事务/并发验证 |
| 2026-12-04 (dev-20261204-011) | screen-history-merge-dev-20261204-011.md | 网版作业网框详情历史合并框+版记录、动作中文、制版/绷网摘要；A001 操作历史可读；H2 夹具补两列 |
| 2026-12-04 (dev-20261204-010) | route-gap-json-table-fix-dev-20261204-010.md | 路线缺版按样式反查漏行修复：MySQL 8.4 下 JSON_VALID + 相关 JSON_TABLE 返回空集，去掉多余 JSON_VALID；B 批放行未关闭待办由此定位 |
| 2026-12-04 (dev-20261203-030) | route-reminder-recalc-gap-entry-dev-20261203-030.md | 缺版提醒随网版洗版/报废/检验失败重算并新周期提醒，路线列表加「待晒版」汇总；批量加载全选/200 上限/自动切页签；admin 加 role17 |
| 2026-12-04 (dev-20261203-029) | route-plate-compat-dev-20261203-029.md | 印刷建议网版保存前核对版位/目数/张力，流水顺序改展示序号；defaultPlateNo 回读核实已存在；缺版重算与批量加载体验另登记 030 |
| 2026-12-03 (dev-20261203-023) | route-change-log-display-dev-20261203-023.md | 业务事件流工艺路线变更：印刷行按结构独立展示序号、带样式号/档案号，样式/档案/网版差异改可读名，0 工时省略，批量加载按样式号升序 |
| 2026-12-03 (dev-20261203-022) | route-print-style-load-dev-20261203-022.md | 印刷工序印序带出样式名称（手填不覆盖）与「从样式加载」批量生成，链规则抽公共模块；后端仅补版位字段 |
| 2026-12-03 (dev-20261203-020) | route-print-chain-single-style-dev-20261203-020.md | 工艺路线印刷工序改「网版/菲林/样式」整条链单选：一行一样式、草稿可保存提交拦、缺版站内信+待办并在网版放行后自动关闭；迁移432新增事件配置 |
| 2026-12-03 (dev-20261202-023) | bom-requirement-implementation-dev-20261202-023.md | 多层需求计划实施与确认存储提案：成品逐层抵扣、明细表及待批三表方案 |
| 2026-12-03 (dev-20261203-015) | die-drawings-dev-20261203-015.md | 刀模图纸功能落地记录：附件来源 engineering_die、DIE_DRAWING 分类、菜单 449 权限、与产品侧刀模图边界、重做不复制；0 条真实图纸待运行态验收 |
| 2026-12-03 (dev-20261202-011) | printing-retirement-dev-20261202-011.md | 印刷阶段二退役实施：迁移430下线8张空旧表及14外键，退役包运行态/打印页复验、12类QA事实摘要不变、固定测试夹具与基线收缩；待独立审核 |
| 2026-12-02 (dev-20261202-008) | die-usage-ledger-design-dev-20261202-008.md | 刀模使用记录（领用/归还）设计：单表 engineering_die_usage、在借唯一、FOR UPDATE 并发、接口/页面/回滚；迁移 417 未执行 |
| 2026-12-02 (dev-20261202-007) | die-module-industry-benchmark-dev-20261202-007.md | 刀模模块现状与业内对标核查：台账/状态机/产品关联/导入导出、寿命与借还缺口、库位双真源、文档更正与遗留 |
| 2026-12-02 (dev-20261202-002) | printing-three-object-model-dev-20261202-002.md | 印刷三对象模型（样式/档案/实体底片）：表结构、页面、出片/拆片/制版/齐套流程、追溯、编号、两阶段迁移与回退；未定项单列 |
| 2026-11-28 | printing-style-model-dev-20261128-008.md | 菲林样式与多菲林制版数据建模（不新增表） |
| 2026-11-25 (dev-20261125-007) | printing-resource-v2-contract-dev-20261125-007.md | 印刷资源重构 P01：模型与接口契约设计 |
| 2026-11-25 (dev-20261125-004) | pick-allocation-plan-dev-20261125-004.md | 生产领料方案C：不预占、分配守恒与重排、受控保存、指定批次发料、混批审批、物料聚合和两种打印；用户确认修订与验证证据 |
| 2026-11-18 (dev-20261118-008) | material-dual-measurement-review-dev-20261118-008.md | 物料实物单位与采购计价单位整链独立验收：统一公式、档案默认、采购冻结与逐卷实收、库存及预留；补修 877de6b5 复核通过、整仓门禁 exit0，运行态未验 |
| 2026-11-11 (dev-20261111-010) | bom-fullflow-acceptance-dev-20261111-010.md | 多层制造BOM全流程集成验收（H）：B—G 提交白名单、后端46例/前端7例复跑、迁移356-359与三本账痕迹、反例核对；代码级通过，运行态与真实闭环未验证 |
| 2026-11-11 (dev-20261111-011) | material-spec-attr-retire-dev-20261111-011.md | 退役遗留两表 inventory_material_spec_attr_def/value（解除 pre-push 基线门禁）：零引用与零行核查、方案A/B比较、迁移358行数守卫与回退步骤（未执行DDL） |
| 2026-11-11 (dev-20261111-006) | bom-confirm-design-dev-20261111-006.md | 净需求持久确认设计提案（仅方案）：请求级幂等、供需分配唯一键、事务锁顺序、失效供给重算、与013逐卷预留边界、迁移回退；未建表未执行DDL |
| 2026-11-11 (dev-20261110-013) | roll-stock-dev-20261110-013.md | 卷材逐卷收发退：原采购明细多卷计划、面积唯一余额、稳定卷/位置身份、原成本退料及红冲、批次明细与同批多卷双层门禁；迁移357仅准备，真实库/生产008衔接待验收 |
| 2026-11-11 (dev-20261111-006) | bom-net-requirement-dev-20261111-006.md | 多层制造净需求（D阶段）第一步：有理数精确耗用、显式 sub_bom 多层汇齐与确定性净额、服务端可信库存/采购/生产供给、只读 preview 与 26 项定向测试；持久确认与新表未实现 |
| 2026-11-11 (dev-20261111-005) | bom-window-dev-20261111-005.md | 制造BOM独立窗口（C阶段）：材料行入口、方案候选与采用回填、product×material 主方案随父保存（带 schemeRevision）、下层路径返回与未保存保护；前端代码与定向测试完成，运行态联调与 C 验收等待 B 复验 |
| 2026-11-11 (dev-20261111-004) | bom-backend-dev-20261111-004.md | 制造BOM后端能力（B阶段）：产出身份、显式下层引用与防环、产品JSON主方案同事务、正小数精度与单位依据、路线/规范MATERIAL身份；迁移356未执行 |
| 2026-11-11 (dev-20261111-003) | bom-data-contract-dev-20261111-003.md | 多层BOM-A数据模型与接口契约（v2退修）：路线/作业规范MATERIAL身份、主方案A/B/C评估、有理数精确比例、请求级幂等、库存身份原始证据、G后端快照、B—G白名单及37场景归属（未实施） |
| 2026-11-11 (dev-20261111-002) | bom-phased-dispatch-dev-20261111-002.md | 多层制造BOM分阶段实施：八子任务、OpenClaw/Hermes分工与独立验收依赖 |
| 2026-11-11 (dev-20261111-001) | bom-manufacturing-plan-dev-20261111-001.md | 多层制造BOM完整方案与逐项自查：6—19最终口径、撤回8/9推断、窗口保存、净需求与生产库存闭环；实施追踪dev-20261111-002仅登记待开始 |
| 2026-11-10 (dev-20261110-014) | bom-manufacturing-schemes-discussion-dev-20261110-014.md | 多层BOM制造方案讨论纪要：产品主方案、单种产出、多层投入关系及异机接续议题12—15 |
| 2026-11-10 (dev-20261110-011) | multilevel-bom-multioutput-audit-dev-20261110-011.md | 本地ERP多层BOM与多产出实证排查：真实库/API最小测试、下达及领料阻塞、AUX000107卷料裁切与单位建模建议 |
| 2026-11-07 (dev-20261107-015) | shunyutong-led-import-dev-20261107-015.md | 舜禹通6条LED正式导入，品牌确认及逐行回查，PPA/停产备注保留 |
| 2026-10-24 (dev-20261024-004) | material-classify-backend-preparation-dev-20261024-004.md | 物料归类闭环与导入1A：阶段二后端实施及308应用记录 |
| 2026-10-24 (dev-20261024-008) | material-reclassify-dryrun-dev-20261024-008.md | 物料分类与属性只读试算（阶段一）：分类分布、未归类与人工确认规模 |
| 2026-10-23 (dev-20261023-005) | material-master-normalization-design-dev-20261023-005.md | 物料主数据规范化设计：大类、品类、字段拆分与必填规则（设计稿，未实施） |
| 2026-10-23 (dev-20261023-004) | prod-env-deploy-backup-dr-dev-20261023-004.md | 内网生产环境部署方案：部署、备份、快速恢复与应急（设计稿，未实施） |
| 2026-10-23 (dev-20261022-023) | bom-group-display-style-correction-dev-20261022-023.md | BOM 组合序号展示纠正复盘：恢复编辑器原样式并同步详情、审核、打印和作业规范页面 |
| 2026-10-19 (dev-20261019-027) | engineering-drawing-work-spec-discussion-dev-20261019-027.md | 工程图集与作业规范结构图换版讨论纪要：原始问题、已核实现状、025/026/021 状态、多来源与接口未决项 |
| 2026-10-19 (dev-20261019-009) | order-attachment-discussion-overreach-dev-20261019-009.md | 报价转订单附件讨论越界与撤回复盘：撤回九文件，记录六项错误与执行边界 |
| 2026-10-18 (dev-20261018-030) | customer-address-contacts-dev-20261018-030.md | 客户地址簿：联系人管理、公司地址补齐与自动建址 |
| 2026-10-16 (dev-20261016-086) | incident-20261016-sys_task-mass-update.md | sys_task 全表误刷事故：无WHERE覆盖280行、binlog before镜像还原与恢复核查、三项待批准预防提案 |
| 2026-10-16 (dev-20261016-077) | attachment-center-capability-inventory-dev-20261016-077.md | 旧附件中心能力与调用方清单：27条搜索命中（26实例+1测试文本）、Props/Emit/Expose及隐含保存链覆盖差异，供071/050替换收敛 |
| 2026-10-15 (dev-20261015-019) | sample-workbench-handoff-dev-20261015-019.md | 打样工作台四阶段交接：015/016已推送，017半成品及迁移285未执行，018待办与接手验收 |
| 2026-10-14 (dev-20261014-037) | migration-number-collisions-dev-20261014-037.md | 迁移撞号复盘：账本断号 99（从未执行）/212/213（执行过未记账）+ 同号多文件 25 组对照表（18 组经改号整改、7 组未解决；本库未见效果丢失） |
| 2026-10-14 (dev-20261014-010) | migration-file-gap-inventory-dev-20261014-010.md | 迁移文件缺失盘点：账本 211 号 vs 仓内 25 个（缺失 187，可恢复 185，不可恢复仅 192/194；被引用 10 个；附断号 99/212/213 与同号多文件 25 组） |
| 2026-10-13 (dev-20261013-037) | attachment-refs-unification-plan-dev-20261013-037.md | 附件 refs 统一方案：产品资料库并进公共上传组件（口径 9 条 + M0—M5 拆分与合并） |
| 2026-10-13 (dev-20261013-008) | product-spec-full-snapshot-plan-dev-20261013-008.md | 作业规范完整发布快照：方案与四阶段修复任务（009—012） |
| 2026-10-13 (dev-20261012-036) | att-v1b-11-testdata-orphan-inventory-dev-20261012-036.md | 测试附件与孤儿文件清理核查（ATT-V1B-11，只读候选清单） |
| 2026-10-12 (dev-20261012-032) | att-v1b-07-old-attachment-retire-dev-20261012-032.md | 旧附件组件退役与代码清理（删无引用 AttachmentUploadDialog；Panel/Uploader 保留） |
| 2026-10-12 (dev-20261012-031) | att-v1b-06-history-attachment-compat-dev-20261012-031.md | 公共附件历史兼容与迁移策略收口（A段 refs / B段 LEGACY） |
| 2026-10-12 (dev-20261012-029) | att-v1b-04-sample-order-dev-20261012-029.md | 样品单接入公共附件中心与同链路只读展示 |
| 2026-10-11 (dev-20261011-041) | product-work-spec-merge-bom-die-table-dev-20261011-041.md | 作业规范·合并 BOM 与刀模位置为一张表（末列就地编辑） |
| 2026-10-11 (dev-20261011-040) | product-work-spec-top-three-column-layout-dev-20261011-040.md | 产品作业规范顶部三栏（结构图/凹凸条件/备注）与加工要求升格为备注 |
| 2026-10-11 (dev-20261011-025) | customer-doc-controlled-p0-audit-dev-20261011-025.md | 客供资料受控库 P0：现状核查（4 清单） |
| 2026-10-11 | product-work-spec-version-trace-design-20261011.md | JJX ERP 产品作业规范版本与历史追溯设计方案 |
| 2026-10-11 (dev-20261011-004) | product-work-spec-p1-implementation-dev-20261011-004.md | 产品作业规范版本追溯 P1 实施拆解（含 §15 新表提案） |
| 2026-10-11 (dev-20261011-003) | product-work-spec-p0-audit-dev-20261011-003.md | 产品作业规范版本追溯 P0：现状核查与最小闭环评估 |
| 2026-10-10 (dev-20261010-032) | product-spec-layout-and-customer-docs-dev-20261010-032.md | 产品作业规范抽屉布局、组件化与客供资料（来源/类型）讨论结论 |
| 2026-10-10 (dev-20261010-028) | sample-requisition-qr065-and-defect-record-dev-20261010-028.md | 样品需求单 QR-065（挂样品单）与打样不良记录：提案与实施方案 |
| 2026-10-10 (dev-20261010-026) | color-check-sheet-handoff-dev-20261010-026.md | 规范分色检查表工程自查复查与预览打印实施交接方案 |
| 2026-10-10 (dev-20261010-024) | print-spec-panel-dev-20261010-024.md | 印刷规范只读工序、整组备注留痕与指导图预览打印 |
| 2026-10-10 (dev-20261010-020) | product-work-spec-changes-dev-20261010-020.md | 作业规范变更引用、打印选择与实际溢出附页 |
| 2026-10-10 (dev-20261010-018) | product-work-spec-layout-dev-20261010-018.md | 产品作业规范材料口径与纸张网格排版修复 |
| 2026-10-10 (dev-20261010-010) | product-work-spec-sheet-dev-20261010-010.md | 产品作业规范参考纸张布局与工程维护实施 |
| 2026-10-10 (dev-20261010-009) | routing-save-guard-dev-20261010-009.md | 工艺路线新增修改：保存操作与未保存离开提醒方案 |
| 2026-10-10 (dev-20261010-006) | routing-change-log-dev-20261010-006.md | 根治工艺路线修改流水误报与明细差异漏记 |
| 2026-10-09 (dev-20261009-056) | work-order-material-calculation-dev-20261009-056.md | 工单用料计算与历史方案复用需求方案 |
| 2026-10-09 (dev-20261009-044) | bom-project-name-dev-20261009-044.md | BOM项目导入归位并支持未匹配名称原样保存 |
| 2026-10-09 (dev-20261009-041) | bom-import-quantity-source-dev-20261009-041.md | 修复BOM导入实发数量间接覆盖应用料 |
| 2026-10-09 (dev-20261009-039) | bom-applied-quantity-dev-20261009-039.md | BOM应用料改为系统计算并移除Excel录入 |
| 2026-10-09 (dev-20261009-029) | engineering-drawing-workspace-dev-20261009-029.md | 工程图纸操作优化与图纸版本、打印联动 |
| 2026-10-09 (dev-20261009-024) | engineering-drawing-categories-dev-20261009-024.md | 工程图纸名称与上传图种分类统一 |
| 2026-10-09 (dev-20261009-010) | product-spec-preview-dev-20261009-010.md | 产品电子文档集前端预览与打印版式 |
| 2026-10-09 (dev-20261009-009) | sales-order-shortage-permission-dev-20261009-009.md | 销售订单齐套检查统一专用权限 |
| 2026-10-09 (dev-20261008-030) | delivery-address-selection-dev-20261008-030.md | 发货建单接入客户地址簿与公司地址 |
| 2026-10-09 (dev-20261008-013) | production-bom-version-dev-20261008-013.md | 工单继承计划 BOM，统一领料与打印版本取数，保留历史未绑定兼容 |
| 2026-10-08 (dev-029) | customer-shipping-address-book-dev-20261008-029.md | 客户收货地址簿：多收货地址 + 下单/发货默认链（含公司地址候选）（阶段一：DB+后端） |
| 2026-10-08 (dev-024) | merged-delivery-real-data-dev-20261008-024.md | 发货管理接入真实数据 |
| 2026-10-08 (dev-011) | sales-delivery-oqc-flow-dev-20261008-011.md | 销售发货 OQC 放行前置及签收流程修复 |
| 2026-10-08 (dev-009) | qr026-excel-template-dev-20261008-009.md | QR-026 Excel 改为原模板填充 |
| 2026-10-08 (dev-008) | mockito-maker-conflict-dev-20261008-008.md | 统一采购付款测试 Mock 模式，修复全量测试冲突 |
| 2026-10-08 (dev-006) | delivery-excel-export-dev-20261008-006.md | 送货单增加可编辑 Excel 导出 |
| 2026-10-08 (dev-005) | qr026-print-margins-dev-20261008-005.md | QR-026 纸版左右留白统一15mm |
| 2026-10-08 (dev-004) | qr026-print-layout-dev-20261008-004.md | QR-026 纸版送货单位置与字体优化 |
| 2026-10-08 (dev-002) | sales-order-integrity-dev-20261008-002.md | 销售订单金额组成、编辑保护及完工状态同步 |
| 2026-10-08 (dev-001) | purchase-payment-source-dev-20261008-001.md | 采购付款列表来源订单追溯 |
| 2026-10-07 (dev-016) | purchase-payment-approver-dev-20261007-016.md | 采购付款审批人由登录身份获取 |
| 2026-10-07 (dev-015) | purchase-payment-flow-dev-20261007-015.md | 采购付款入口与申请金额口径统一 |
| 2026-10-07 (dev-014) | purchase-order-echo-dev-20261007-014.md | 采购订单供应商与订单类型回显修复 |
| 2026-10-07 (dev-013) | order-amount-alignment-dev-20261007-013.md | 订单金额汇总统一左对齐及采购付款、退货退款同类问题排查 |
| 2026-10-07 (dev-012) | bom-edit-status-dev-20261007-012.md | BOM 修改入口状态限制与驳回编辑规则对齐：行按钮、顶部按钮、入口保护 |
| 2026-10-07 (dev-011) | bom-detail-reuse-dev-20261007-011.md | BOM 详情接入公共明细组件：项目列共用并保留模数、基数 |
| 2026-10-07 (dev-010) | bom-project-column-dev-20261007-010.md | BOM 审核明细补充与修改界面一致的项目列 |
| 2026-10-07 (dev-009) | process-operation-icon-dev-20261007-009.md | 修复公共工序组件只读模式图标不显示：拖拽组件与属性同名导致分支错误 |
| 2026-10-07 (dev-008) | route-process-tabs-dev-20261007-008.md | 工艺路线详情与审核对齐修改界面双层 tabs：分类共用、工序图标及印刷参数分列 |
| 2026-10-07 (dev-007) | approval-components-dev-20261007-007.md | BOM 与工艺路线展示组件及公共审核意见表单：模块内展示复用、跨模块审核表单及验证阻断记录 |
| 2026-09-30 (dev-017) | shortage-alert-atp-phased-plan-dev-20260930-017.md | 齐套判定与缺料预警：占用口径解耦 + 分阶段对齐业内 ATP（实施计划）：002「不预警材料采购」根因复核（共享池/无占位/现货覆盖短路）、v4 定稿 4 处修正（2.3/2.4 两个 gap、在途过滤按各单交期、预占停写、验收数字按实供）、P1~P4 分阶段实施与回退（dev-20260930-017） |
| 2026-09-30 (dev-015) | inbound-source-quantity-dev-20260930-015.md | 生产入库区分「来源批次数量 / 本单数量」并展示处置单据：页面口径没表达清楚（来源批 50 / 本单 45 / 不合格 5，非数据错）；改为只读投影分列展示并列出同批让步入库与报废单据（dev-20260930-015） |
| 2026-09-30 (dev-013) | sample-single-product-dev-20260930-013.md | 样品单一单一成品：新增编辑单产品表单、报价带入边界、后端约束与快照同步 |
| 2026-09-29 (dev-005) | inventory-inspection-stock-carrier-dev-20260929-005.md | 库存「待检」载体三选一：收货→待检库存对齐业内（①库存状态格/②独立待检仓/③隔离表升格）；结论先定③、①为目标态、②不推荐；本轮不做代码实施（dev-20260929-005） |
| 2026-09-29 (dev-003) | iqc-disposition-truth-rootfix-dev-20260929-003.md | IQC 处置真源收敛核查与根治方案（IN260929005 实测 6 条）：关批判据改为「待处置=0 且在途=0」、删 lot/iqc_batch 第二真源计数、隔离状态删列改派生（删 4 个终态枚举）、报废 remark 按送审原因分支、让步件并入原批次口径写死；含工作台单页化（上列表下明细）与 024 §2.2/§7 决策1 的待确认变更（dev-20260929-003，承接 dev-20260928-010） |
| 2026-09-28 | quality-model-governance-merged-20260928.md | 质量模块治理合并版：问题补遗 8 条 + 建表设计规范（默认拒绝 / 准入≥4 条判据 / 表数基线 124 只许缩小，P0 最高优先）+ 待拍板合并 15 条 + 页面三层链路设计 |
| 2026-09-28 | quality-issues-report-20260928.md | 质量/采购模块 E2E 联调问题报告：A~F 六类问题清单（含账目分叉/报废断头/复检入库/字段语义/前端口径/模型膨胀 124 表）、9 条待拍板、CONVENTIONS §15「模型收口与表数增长控制」提案草稿 |
| 2026-09-28 | quality-iqc-scrap-approval-policy-20260928.md | IQC 与 NCR 报废审批阈值口径：IQC 每单审批，非 IQC 按 5 件阈值分流（dev-20260928-030） |
| 2026-09-28 | quality-issues-disposition-proposal-20260928.md | 质量模块问题总处置建议：统一 IQC 处置表、数量真源、迁移路径、历史/权限/读模型和全量验收方案（待用户审核） |
| 2026-09-24 (dev-009) | scope-convergence-waste-line-dev-20260924-009.md | 报废线口径收敛：老卡去重与重定基（真源=dev-20260924-004 系列）——未完成卡 49 张扫描（真相关 15/无关 6）；3 张改写 + 9 张追加收敛块 + 13 张留痕；剪掉的段落全部有归属，无范围黑洞（dev-20260924-009） |
| 2026-09-28 | quality-module-unification-analysis-20260928.md | 质量模块统一口径与历史追溯分析建议：现状证据、数量/谱系问题、无新增表优先的分阶段治理方案 |
| 2026-09-28 | quality-taskcards-review-20260928.md | 质量模块任务卡 dev-20260928-010~016 导出与评审结论：三类风险（重复记账/第二真源/先UI后模型）、逐卡可执行性结论与 7 条待拍板项 |
| 2026-09-24 (dev-037) | event-var-registry-automation-review-dev-20260923-037.md | 事件变量注册表自动化核查（看板 2261）：真误报面 24/160（非 95%）；`sys_event_last_payload` 已在落 payload → 推荐①′（metadata 合并采集键，约 1h，无新表），累积表留二期（dev-20260923-037） |
| 2026-09-30 (dev-012) | test-data-retained-review-dev-20260930-012.md | 逐项复核清理脚本保留项：退役两张无数据无依赖的遗留表，保留仍被代码引用或尚未核对旧数据的表 |
| 2026-09-23 (dev-043) | capa-ledger-status-dev-20260921-043.md | CAPA 最小台账现状核查（看板 2105）：表/号段/菜单391/四态/页面均已实现；结案门禁只覆盖 1/3 条路径（syncFromLot、返工完成两条不查未关闭 CAPA）（dev-20260921-043） |
| 2026-09-23 (dev-029) | doc-no-batch5-prereview-dev-20260923-029.md | 单号·第 5 批执行前复核（看板 2247）：稿子+迁移可用；补 1 条 P1（采购「已收量」前缀查询→source_id，否则拆号后静默重复入库）+ 2 处明确（T 位告警是新接线 / FI 定长已修）（dev-20260923-029） |
| 2026-09-23 (dev-032) | fi-seq-fixed-width-review-dev-20260923-032.md | 完工入库单 FI 序号「2 位定长」隐患复核（看板 2250）：推理链成立 + 三处加重（持续建不出单/上层不可见/两道门禁都漏）+ 同类模式扫描（dev-20260923-032） |
| 2026-09-23 (dev-014) | event-config-page-phase2-status-dev-20260921-014.md | 事件配置页阶段2现状核查（看板 2033）：①~④ 均已实现于 8d0556f7，但 ③「最近发送」恒空（sys_notification.event_code 全 NULL）、注册表仅覆盖 8/160（dev-20260921-014） |
| 2026-09-23 (dev-021) | product-instance-module-gaps-dev-20260921-021.md | 产品实例模块残留缺陷核查（原任务 2060）：新建实例恒 6004、前端 3 端点不存在、3 查询恒 null、状态更新不落库（dev-20260921-021） |
| 2026-09-21 (dev-049) | delivery-print-triplicate-dev-20260921-049.md | 送货单打印 spec：删系统版 + 新增三联纸(241×140 针式)版式 + 纸版对齐模板（dev-20260921-049） |
| 2026-09-21 (dev-044) | restart-regression-checklist-dev-20260921-044.md | 重启后回归清单（037/038/039/040 + 1232/1312/1944/1914）：一次重启收掉整批运行态验证 |
| 2026-09-18 (dev-016) | quality-legacy-fqc-endpoint-inventory-dev-20260918-016.md | 旧质检 /production/quality 端点·页面·菜单 使用方盘点（dev-20260918-016） |
| 2026-09-18 (dev-008) | quality-rework-child-lot-dev-20260918-008.md | 质量管理：供应商返工复检子批次与批次谱系方案（dev-20260918-008） |
| 2026-09-14 (dev-013) | engineering-archive-local-segmentation-dev-20260912-013.md | 历史档案本地结构切割与工序识别实施报告（dev-20260912-013） |
| 2026-09-12 (dev-004) | tag-query-helper-dev-20260912-004.md | 标签查询辅助组件（多选/分组/计数/与或）+ 供应商管理落地（dev-20260912-004） |
| 2026-09-12 (dev-002) | engineering-archive-operability-dev-20260912-002.md | 历史档案录入可运行性修复报告 |
| 2026-09-12 (dev-001) | sample-order-split-dev-20260912-001.md | 样品订单独立表改造实施记录 |
| 2026-09-11 (dev-004) | engineering-archive-import-dev-20260911-004.md | 工程管理历史档案本地识别录入实施报告 |
| 2026-09-11 (dev-003) | film-module-linkage-dev-20260911-003.md | 菲林模块打通链路：档案可用 + 打样联动 + 网版联动（dev-20260911-003） |
| 2026-09-09 (dev-004) | production-execution-workbench-dev-20260909-004.md | 工序执行页工作台化+组件化（任务 1666，Step1 重构/Step2 主从壳） |
| 2026-09-09 (dev-004) | production-execution-all-tree-dev-20260909-004.md | 工序执行「全部工序」树化试点 + 责任汇总移除（任务 1666，dev-20260909-004） |
| 2026-09-09 (dev-002) | login-user-info-structure-dev-20260909-002.md | 登录用户信息结构理顺 + isLeader（A+B+isLeader 数据层） |
| 2026-09-08 (dev-022) | mobile-worker-complete-role-key-fix-dev-20260908-022.md | 完工按钮角色校验失效修复（任务 1633 / dev-20260908-022） |
| 2026-09-07 | purchase-to-iqc-test-report-20260907.md | 库存采购到 IQC 实测报告（2026-09-07） |
| 2026-09-03 (dev-108) | sales-return-order-items-dev-20260903-108.md | 退货来源订单明细加载断链修复方案（任务 1315 / dev-20260903-108） |
| 2026-09-03 | sales-return-product-dimension-refactor-20260903.md | 销售退货单产品化改造方案（1235 设计修正，承接 1315） |
| 2026-09-03 | quality-template-file-mapping-20260903.md | 质量记录模板文件 ↔ 台账对照表（print_template ↔ quality_template_registry） |
| 2026-09-03 | print-backlog-reanalysis-20260903.md | 打印任务全量重分析（2026-09-03，五维判定） |
| 2026-09-02 (dev-103) | print-ink-master-dev-20260902-103-104.md | 1304+1305 实施：打样印刷工序色号字典下拉 + 油墨物料体系化（dev-20260902-103/104） |
| 2026-09-02 (dev-096) | delivery-print-chain-fix-dev-20260902-096.md | 送货单打印数据链修复（任务 1297 / dev-20260902-096） |
| 2026-09-02 | system-gap-analysis-20260902.md |  |
| 2026-09-02 | summary-gap-analysis-20260902.md |  |
| 2026-09-02 | sample-print-color-ink-master-data-20260902.md | 打样印刷工序：色号/油墨录入体系化方案 |
| 2026-09-02 | sales-gap-analysis-20260902.md |  |
| 2026-09-02 | quality-gap-analysis-20260902.md |  |
| 2026-09-02 | purchase-gap-analysis-20260902.md |  |
| 2026-09-02 | production-gap-analysis-20260902.md |  |
| 2026-09-02 | product-gap-analysis-20260902.md |  |
| 2026-09-02 | inventory-gap-analysis-20260902.md |  |
| 2026-09-02 | ink-material-candidates-20260902.md | 油墨物料初筛候选（dev-20260902-104） |
| 2026-09-02 | engineering-gap-analysis-20260902.md |  |
| 2026-09-02 | biz-requirement-design-20260902.md |  |
| 2026-09-01 (dev-124) | print-center-ux-dev-20260901-1240.md | 打印中心体验：data 类跳转 + 三态标识（dev-20260901-1240） |
| 2026-09-01 (dev-124) | kanban-task-log-dev-20260901-1249.md | 看板任务状态/负责人变更加操作日志（dev-20260901-1249） |
| 2026-09-01 (dev-123) | print-log-biz-dev-20260901-1237.md | 打印日志加业务单据维度：biz_type+biz_id（dev-20260901-1237） |
| 2026-09-01 (dev-123) | order-review-print-dev-20260901-1238.md | 订单评审模板联动打印：QR-047 合同评审记录表 + QR-053 合同更改评审单（dev-20260901-1238） |
| 2026-09-01 (dev-123) | inquiry-print-dev-20260901-1239.md | 询价-样品需求单联动打印：QR-065（dev-20260901-1239） |
| 2026-09-01 (dev-086) | product-biz-attachments-dev-20260901-086.md | 产品档案聚合查看业务流转附件（dev-20260901-086） |
| 2026-09-01 (dev-085) | orphan-report-pages-dev-20260901-085.md | 孤儿报表页处理：purchase/report 挂菜单 + inventory/report 删除（任务 1270 / dev-20260901-085） |
| 2026-09-01 (dev-077) | sales-receipt-update-delete-dev-20260901-077.md | 1262 实施：销售收款单补 update/delete 端点 + 订单付款状态回写联动（dev-20260901-077） |
| 2026-09-01 (dev-076) | sales-invoice-update-dev-20260901-076.md | 1261 实施：销售发票补 update 端点（dev-20260901-076） |
| 2026-09-01 (dev-061) | purchase-invoice-page-dev-20260901-061.md | 采购发票管理前端页面（dev-20260901-061） |
| 2026-09-01 (dev-052) | sales-receipt-writeback-dev-20260901-052.md | 收款回写订单付款状态（dev-20260901-052） |
| 2026-09-01 (dev-051) | sales-delivery-write-side-dev-20260901-051.md | 发货单写入侧补齐：单据+签收+打印（dev-20260901-051） |
| 2026-09-01 | production-mobile-pda-feasibility-20260901.md |  |
| 2026-08-31 | sales-module-closure-analysis-20260831.md |  |
| 2026-08-31 | print-system-analysis-20260831.md |  |
| 2026-08-30 | enum-redundancy-audit-20260830.md |  |
| 2026-08-30 | enum-field-naming-audit-20260830.md |  |
| 2026-08-19 | production-module-inventory-20260819.md |  |
| 2026-08-01 | e2e-check-report-20260801.md | JJX ERP 跨模块链路 E2E 核对报告（DEV-459） |
| ---- | trace-timeline-design.md | TraceTimeline 流水组件 · 设计方案（统一事件流 v3：主表查询 + 前端解析 + 按需加载） |
| ---- | trace-attachment-per-operation.md | 流水附件按操作精确归属（方案二） |
| ---- | task-1286-attachment-chain-audit.md | 1286 横向核查：带证据操作的附件归属链路断点清单（dev-20260902-090） |
| ---- | task-1284-operation-preview-evidence-fix.md | 1284 修复：操作弹窗证据上传时序导致附件不进流水（dev-20260902-089） |
| ---- | system-menu-restructure.md | 系统管理模块菜单重构（dev-20260828-039） |
| ---- | stock-alert-event-chain-fix.md | dev-20260828-049 库存预警事件链路修复（事件名/注册/静默失败） |
| ---- | sample-order-change-log.md | dev-20260828-047 样品单编辑接入变更记录（流水显示"没有修改内容"修复） |
| ---- | role-menu-ancestor-backfill.md | dev-20260828-040 修复角色授权缺失祖先菜单导致子树丢失 |
| ---- | quotation-status-enum-cleanup.md | 报价单重构状态魔法值替换（20 处） |
| ---- | project-health-report.md | JJX ERP 项目全面体检报告 |
| ---- | production-wp-a-assignment-design.md |  |
| ---- | production-v1-release-fix-report.md |  |
| ---- | production-v1-fix-pack-report.md |  |
| ---- | production-v1-final-review.md |  |
| ---- | production-v1-acceptance-audit.md |  |
| ---- | production-role-config-driven.md | dev-20260828-046 生产身份改为配置驱动（role_key 名单 + 兜底不中断） |
| ---- | production-p4b-trace-read-model-api-report.md |  |
| ---- | production-p4a-trace-domain-design.md |  |
| ---- | production-p4-final-frontend-acceptance-report.md |  |
| ---- | production-p3c-implementation-report.md |  |
| ---- | production-p3b-implementation-report.md |  |
| ---- | production-p3a-quality-integration-design.md |  |
| ---- | production-p3-git-final-commit-report.md |  |
| ---- | production-p3-final-acceptance-report.md |  |
| ---- | production-p2c-implementation-report.md |  |
| ---- | production-p2b-implementation-report.md |  |
| ---- | production-p2a-workreport-domain-design.md |  |
| ---- | production-p2-git-commit-report.md |  |
| ---- | production-p2-final-acceptance-report.md |  |
| ---- | production-p1d-implementation-report.md |  |
| ---- | production-p1c-implementation-report.md |  |
| ---- | production-p1b-implementation-report.md |  |
| ---- | production-p1a-implementation-report.md |  |
| ---- | production-p1-work-package-plan.md |  |
| ---- | production-p1-final-acceptance-report.md |  |
| ---- | production-p0-p1-git-commit-report.md |  |
| ---- | production-p0-implementation-report.md |  |
| ---- | production-p0-domain-cleanup-plan.md |  |
| ---- | product-trace-design.md | 产品主线追溯（工程/产品模块接入流水）设计方案 v2 |
| ---- | orphan-menu-and-dead-file-cleanup.md | dev-20260828-042 + 043 数据清理与死文件删除 |
| ---- | operation-evidence-attachment-closeout.md | dev-20260828-048 操作弹窗凭证附件收口（送样看不到附件 + 同类 11 处） |
| ---- | module-redesign.md | ERP 模块职责与菜单分配方案 |
| ---- | menu-ancestors-backfill.md | dev-20260828-045 全库重算 sys_menu.ancestors |
| ---- | kanban-task-split-status-info-dev.md | 看板任务接口拆分：状态流转 / 内容更新（修复 @Log bizStatus 空值 500） |
| ---- | kanban-optimization-analysis.md | 任务看板/任务列表 全量查询优化分析 |
| ---- | file-upload-analysis.md | 文件管理分析（附件上传现状 + ERP 查看体验方案） |
| ---- | file-management-plan.md | 文件管理方案（附件存储 · 备份预警 · 链路显示） |
| ---- | eventbus-design.md | EventBus 事件驱动方案 |
| ---- | event-driven-plan.md | 事件驱动联动方案 |
| ---- | decision-report-production-2026-08-28.md | 生产报工剩余决策项（一页纸，2026-08-28） |
| ---- | db-audit-report.md | 数据库表结构审计报告 |
| ---- | approval-matrix.md | 生产报工审批矩阵（2026-08-28 定稿） |
| ---- | analysis-report.md | 项目分析报告 |
| dev-20260908-001 | purchase-iqc-six-fixes-dev-20260908-001.md | 采购至 IQC 六项问题修复方案与验证记录（覆盖 dev-20260908-001～006） |
| dev-20260909-004 | auto-complete-task-chain-dev-20260909-004.md | 任务完成链简化：中间节点自动完成+工序完工收口根任务+完工权限（2026-09-09） |
| dev-20260909-005 | fqc-close-loop-dev-20260909-005.md | FQC闭环方案：分批检验+不合格台账+完工防漏门（2026-09-09，待拍板） |
| dev-20260909-006 | unified-inventory-item-dev-20260909-006.md | 方案A：材料/产品档案分立、库存身份与引擎统一（任务1673） |
| dev-20260909-011 | fqc-rework-close-loop-dev-20260909-011.md | FQC分批检验、不良余量与独立返工执行闭环实施记录 |
| dev-20260909-010 | inventory-menu-reorg-dev-20260909-010.md | 采购、质量、库存与生产职责重组及独立质量管理菜单实施记录 |
| 2026-09-10 | ops-monitoring-plan-20260910.md | 运维监控方案：应用内自检 + 宿主探针 + 告警 + 处置（把「运维监控」升级为环境体检台） |
| 2026-09-07 | engineering-routing-change-log-analysis-20260907.md | 工程管理工艺路线流水缺口核查与改造方案 |
| 2026-09-06 | e2e-shortage-to-production-test-plan-20260906.md | E2E 全链路测试计划：生产缺料 → 采购 → 收货 → 检验 → 入库 → 生产领料 → 生产 |
| 2026-09-06 | purchase-receive-test-plan-20260906.md | 采购模块测试方案：覆盖 2026-09-06 收货 400 Bug 回归 |
| 2026-09-04 | delivery-print-dual-layout-dev-20260904-017.md | 送货单打印双版式：系统版 + QR-026 纸版复刻（dev-20260904-017，任务1418） |
| 2026-09-04 | log-actions-draft-20260904.md | LogActions 常量草案（阶段2 铺码清单，dev-20260904-007） |
| 2026-09-04 | log-actions-inventory-20260904.md | 全站 @Log 摸底原始清单（阶段2 铺码用，机械抽取） |
| 2026-09-04 | mobile-business-review-20260904.md | 移动端业务复查 · 第0步静态核查报告（任务 1420） |
| 2026-09-04 | mobile-test-checklist-20260904.md | 移动端（手机/PDA/扫码枪）从头测试清单（任务 1420） |
| 2026-09-04 | print-common-layer-dev-20260904-019.md | 打印公共层：组件+composable 抽取（dev-20260904-019，任务 1417 后续） |
| 2026-09-04 | production-order-print-dual-layout-dev-20260904-016.md | 生产工单打印（列表批量+列勾选，内容对齐 QR-005）双版式（dev-20260904-016，任务1417） |
| 2026-09-04 | purchase-order-print-layout-select-dev-20260904-015.md | 采购订单打印页：版式二选一（系统版 / QR-024 纸版复刻）样板（dev-20260904-015） |
| 2026-09-04 | quotation-edit-attachment-trace-dev-20260904-008.md | 报价修改流水挂附件：明细行产品文件库上传归属该次修改操作行（dev-20260904-008） |
| 2026-09-04 | task-1232-demo-data-plan-20260904.md | 任务 1232：销售主流程演示数据跑通（P0，前置验证） |
| 2026-09-04 | trace-action-dev-20260904-007.md | 流水操作动作化：@Log 加 action 中文动作文案（阶段1 框架，dev-20260904-007） |
| 2026-09-03 | dashboard-stock-perm-gate-dev-20260903-115.md | 首页仪表盘库存区块按权限收敛（dev-20260903-115） |
| 2026-09-03 | inquiry-edit-trace-fixes-dev-20260903-116.md | 询价修改流水修复：单价精度误报 + 修改上传附件归属操作行（dev-20260903-116） |
| 2026-09-03 | tags-view-refresh-redirect-dev-20260903-114.md | 标签页右键刷新路径翻倍修复（dev-20260903-114） |
| 2026-09-03 | test-plan-trial-run-20260903.md | JJX ERP 试运行前系统级测试计划 |
| 2026-09-02 | bizflow-dialog-dead-tabs-cleanup-dev-20260902-088.md | 清理询价转报价弹窗无效 Tab（任务 1278 / dev-20260902-088） |
| 2026-09-02 | change-ledger-dev-20260902-101.md | 变更记录台账（QR-071 电子台账，任务 1302 / dev-20260902-101） |
| dev-20260910-005 | order-level-completion-dev-20260910-005.md | 工单级统一收口（PC+移动端）：一级负责人一次完成整张工单全部工序，逐工序前置聚合校验、最后一道自动生成 FQC |
| 2026-09-10 | hr-module-plan-20260910.md | 人事管理模块方案（员工档案与账号解耦、可选关联；数据模型/分期/权限/导入与部门映射/待拍板项） |
| 2026-09-17 | quality-refactor-e2e-dev-20260917-014.md | 质量管理重构 E2E 验收：检验批模型（分批/余量）、不良台账（返工/让步接收/报废）、复检=更正+差额入库（dev-20260917-014） |
| dev-20260921-047 | die-data-import-dev-20260921-047.md | 刀模老台账导入：28 张表 / 19,373 行 → 去重 12,134 条入 engineering_die（状态映射、跨表合并、库位规范化修正） |
| dev-20260921-050 | frame-data-import-dev-20260921-050.md | 网版老台账导入：6 张表 7,291 个网框 → engineering_screen_frame + 4,503 个 ACTIVE 版面（空框 2,788 EMPTY） |
| dev-20260924-023 | notnull-write-path-audit-dev-20260924-023.md | NOT NULL 写入路径同类问题审计（`Field 'xxx' doesn't have a default value`）：全库 360 个候选列扫描——真雷仅 IQC 单 inspection_id 一类 5 处（迁移 220/221 已修）；另留 1 处错映射必炸接口与 2 处门禁口径冲突待拍板 |
| dev-20260926-001 | supplement-production-flow-dev-20260926-001.md | 补产主流程闭环与追溯修复：物料出库确认后按原路线生成补产任务，补报/补产分流并修正工单对账 |
| dev-20260926-002 | supplement-report-guardrails-dev-20260926-002.md | 补产报工按任务剩余额度、NCR已完成报废量及已确认发料来源校验，移除旧末道入口 |
| dev-20260926-005 | fqc-rework-child-integrity-dev-20260926-005.md | FQC返工子批纳入严格巡检口径：可判上限、工单有效合格累计和入库检查统一按批次谱系计算 |
| dev-20260926-007 | scrap-replacement-balance-dev-20260926-007.md | 报废补产候选按已完成报废量扣减有效替补申请量，两个入口统一显示剩余可补额 |
| dev-20260926-006 | work-order-reconciliation-dev-20260926-006.md | 工单数量对账区分各工序计划投入/审批产出、末道产出、补产、FQC良品和待检批次，不再将报工差额标为实物在制 |
| dev-20260926-008 | work-order-overproduction-boundary-dev-20260926-008.md | 核查普通工单计划200产出210的报工/FQC/入库限制，提出工单级授权上限与超计划库存口径供确认 |
| dev-20260926-009 | operation-overrun-reporting-dev-20260926-009.md | 正常工序超计划实绩评估：统一工单授权上限、逐工序展示、排除串行重复累计且不伪造实物WIP |

| dev-20261008-017 | orphan-product-inventory-cleanup-dev-20261008-017.md | 清理两条手动删除产品后的孤立库存身份：受控迁移245、八类引用保护、库存五项核验全零 |

| dev-20261008-019 | clean-test-data-products-dev-20261008-019.md | 测试数据清理新增显式产品选项：范围预览、保留引用阻断、关联顺序及残留核验，10项模拟测试 |

| dev-20261008-020 | merged-delivery-mock-dev-20261008-020.md | 多订单合并发货前端mock样稿：选单、数量校验、六行送货单预览及演示详情，业务后端待后续实现 |

| dev-20261008-021 | delivery-workbench-preview-dev-20261008-021.md | 发货管理上下分区前端样稿：主页面选明细、部分数量、下区演示发货记录及订单待发占用联动 |

| dev-20261009-002 | product-code-generator-layout-dev-20261009-002.md | 公共产品编码组件三行两列：底部序号与只读实时产品编码并排；验证由用户执行 |

| dev-20261009-007 | quotation-shipping-fee-dev-20261009-007.md | 报价单补运费字段（对齐销售订单口径）：sales_quotation 加 shipping_fee；total=未税小计+税额+运费、final=total-折扣；转订单透传运费；表单/详情/打印/Excel 增列 |

| dev-20261009-006 | product-price-permissions-dev-20261009-006.md | 产品模块独立价格维护：查看/修改权限、普通表单移除价格、并发保护与调价日志；验证由用户执行 |

| dev-20261009-008 | quotation-order-taxrate-fix-dev-20261009-008.md | 报价税率注解归位（@DecimalMax(100) 从税额字段挪回税率）+ 报价转订单税率去÷100 直接透传；修正「新增报价报税率不能大于100」与「转单税额差100倍」 |

| 2026-10-12 | common-attachment-v1a-20261012.md | 公共附件V1-A后端实施、迁移静态审查、回填预演、接口及人工验收限制（未执行迁移/未提交） |

| dev-20261012-002 | v1a-runtime-acceptance-dev-20261012-002.md | 公共附件V1-A运行时验收：271/272已记账执行；第1/10项PASS、第2/3/5/6/7/9项BLOCKED（后端未运行）、第8项FAIL（17条质量模板硬引用断链）；结论NO-GO |

| dev-20261012-002 | v1a-runtime-acceptance-round2-dev-20261012-002.md | V1-A运行时验收第二轮（后端已运行）：临时上传FAIL（biz_type非空无默认值）、保留期两分支FAIL、旧接口/元数据/权限/受控保护PASS；结论NO-GO |

| dev-20261012-002 | v1a-runtime-p0-fix-dev-20261012-002.md | V1-A P0修复+运行时补验：迁移273放开biz_type/biz_id可空、旧上传建档标BOUND、保留期预演改判历史口径；273已执行、后端已重启，TEMP/BOUND/ORPHAN/RETENTION_PERIOD/旧接口5项补验PASS；硬引用19条误伤仍留待拍板 |

| dev-20261012-002 | v1a-hardref-b-fix-dev-20261012-002.md | V1-A硬引用误伤修复（代码侧B）：质量模板硬引用加「附件建档时间≤模板建档时间」异常防护、hasFile改为有效性判定并置空无效fileId（防前端错误下载）；19条异常引用逐条对账（8文件缺失可恢复/11 ID碰撞/0仍有效）+数据侧A的SQL草案（未执行） |

| dev-20261012-002 | v1a-hardref-precheck-dev-20261012-002.md | V1-A数据修复前只读核查：5~11为产品客供/工程图（含7~11现行受控图纸）、产品ID已漂移1→3；三份快照均无biz_type='quality_template'→19条模板file_id系seed占位（11重复）无恢复依据，建议全置空；两个独立决策+274a/274b逐行SQL草案+影响面（AUTO_INCREMENT/引用表/权限/触发器） |

| dev-20261012-002 | v1a-final-closeout-dev-20261012-002.md | V1-A收口（最终）：遗留问题登记 dev-20261012-011 并挂接本任务；重启后B运行时5项复验全PASS（jar含B/解绑ref11通过/19条模板hasFile=false且fileId=null/其他引用未受影响；合法保护实机样本缺失记未验证）；建议GO |

| dev-20261012-002 | common-attachment-v1b-frontend-design-dev-20261012-002.md | 公共附件V1-B前端设计方案（v2 收敛）：保留 AttachmentCenter+useAttachmentRefs+attachmentRef 总架构，子组件按复杂度拆；新增 TEMP 待绑定状态机（关弹窗/保存失败/部分成功/重复提交/刷新重开 + 仅会话保留项）、两段式历史附件读取（refId≠attachmentId，禁按id去重、禁自动转BOUND）、重复检测修正（temp 端点无响应头→绑定后 by-sha256，后端口径缺口G1-G5）、locked/readonly 只做组件能力、五页保存链路实测核查、短WP（试点=销售订单）+首批 Codex 范围（只做 WP1/WP2） |

| dev-20261012-002 | common-attachment-v1b-wp1-wp2-dev-20261012-002.md | 公共附件V1-B WP1+WP2 实施+补缺+最终验收：新增 attachmentRef.ts/useAttachmentRefs.ts/AttachmentCenter.vue/AttachmentTempUploader.vue/AttachmentEnum.ts；队列强制 userId+sourceType+draftId；后端 refs 链路回填 fileName/fileSize/fileType（exist=false）；重启后验收 1/2/3/6 PASS（refs 与 product 元数据与库一致、旧API与权限未受影响）、第4项静态PASS、requestKey 同形异内容碰撞为 fail-closed 低风险（改进建议未实施）；未提交 |

| dev-20261012-002 | common-attachment-v1b-wp3-inquiry-dev-20261012-002.md | 公共附件V1-B WP3 询价单试点+队列核查+加固：主表单 AttachmentPanel→AttachmentCenter（draftId 生命周期、保存后 bindPending、partial/all-failed 提示与队列保留、编辑直连）、详情弹窗 readonly；§8 只读时序核查认定无丢队列/重复绑定/误报保存失败缺陷（R1-R3 加固建议）；§9 已落 R1+R2（nextTick 保证 props 同步、绑定异常隔离不误报整单失败）与"新键持久化成功才清旧键"；R3 按指令未做；vue-tsc 通过，浏览器验收待人工 |

| dev-20261012-002 | common-attachment-v1b-closeout-registration-dev-20261012-002.md | 任务包 JJX-COMMON-ATTACHMENT-V1B-CLOSEOUT 登记报告：12 条子任务已入 sys_task = ATT-V1B-01..12 / dev-20261012-026~037（01 置 READY，其余按依赖 REGISTERED）；含包内↔正式码映射、查重判定（002 总任务/011 仅关联不动状态/024 保留交互项并指针/025 为上游依赖/003 关联 031）、依赖顺序图、状态口径（DB 无 READY 故统一 status=0 + 包内状态记 description/remark）、未执行声明（未改代码/未测试/未重启/未提交）；建议下一项 ATT-V1B-01，注意 025 的 9 编码未定限制分类显示项 |

| dev-20261012-030 | att-v1b-05-product-attachment-inventory-dev-20261012-030.md | ATT-V1B-05 产品附件入口盘点（只读）：产品模块无通用附件上传入口；唯一接入候选=产品详情「业务流转附件」只读聚合（前端 ProductDetail.vue:271-315/456-468 + 后端 ProductController:88 → ProductServiceImpl.getBizAttachments 走 legacy biz_type/biz_id）；不接入 5 项（ProductFileLibrary/CustomerDocPanel/菲林/作业规范文档集/ProductSpecDrawer）；待拍板 3 项（是否切 refs 含 refsByProduct 语义差异、是否新增通用上传入口、是否统一"一级｜二级"显示）；未改代码/库 |

| dev-20261012-010 | sample-copy-plan-product-source-dev-20261012-010.md | 打样工作台「复制打样方案」新增第三来源「成品方案」设计稿：routing_item/bom_item→打样工序行的字段传承对照表、只带已批准且现行、追溯与快照、材料编码口径、权限与影响面、5项待拍板、8条验收用例与规范更新建议；不含实现 |

| dev-20261012-012 | sample-copy-plan-product-source-dev-20261012-012.md | 打样工作台「复制打样方案」新增第三来源「成品方案」实现：后端只读接口 GET /sales/sample-order/{orderId}/product-plan（已批准现行 BOM+路线→打样工序行形状，卡片按路线父行分组、材料按 process_id 挂载）+ 前端第三 tab 与追加/覆盖单选（三来源共用 applyCopiedRows）；更正设计稿 4.5（工序 materials JSON 已含 materialId/materialCode，无需改结构）；mvn/vue-tsc 通过 |

| dev-20261012-039 | bom-item-common-material-dev-20261012-039.md | BOM 材料「整单通用」标记 + 源头校验：engineering_bom_item 增 is_common（迁移274）；未挂工序且未标通用→提交审核拦截（checkBomForSubmit）；前端「通用」列 + 导入后未匹配项目弹窗提示；不静默、不丢数据 |

| dev-20261012-040 | att-dict-01-dev-20261012-040.md | ATT-DICT-01：公共附件资料类型字典迁移脚本（一级5+二级24，编码定稿）产出；编号 274→275（274 已被 dev-20261012-039 占用）；关键适配：utf8mb4_unicode_ci 下 GENERAL=general 同键冲突→旧键改 general_legacy 停用；沙箱同 collation 连跑两遍幂等通过；未执行/未改库/未提交 |

| dev-20261012-041 | att-dict-02-dev-20261012-041.md | ATT-DICT-02 收口：清 Redis 字典缓存（DEL system:dict:attachment_document_type=1，attachment_category 不存在；清后扫描空）；只读复核账本(version=275/含275)、字典(一级active=5/二级active=24/旧两项停用)、接口 /system/attachment/refs/document-types 返回新编码；未改库未提交 |

| dev-20261012-042 | att-dict-03-dev-20261012-042.md | ATT-DICT-03：8 来源×可选二级类型对照表（接口按 is_active 过滤；各一级 sources 与口径完全一致、无零类型来源）+ validate 三段校验静态核对（二级存在启用/ ext_data parent+sources / 一级启用 / 来源匹配；create:47、update:131 调用点）；运行时探针待批准 |

| dev-20261012-035 | att-v1b-10-status-enums-dev-20261012-035.md | ATT-V1B-10：清 check:status-enums 存量违规——usePrintFieldSuggest 本地映射改 ScreenFrameStatusEnum（保留 EMPTY 空框/未制版差异）；OrderBatchActions 5 处数字→ProductionOrderStatusEnum（plan/work_order 同词表已核）；基线 130→122 仅删 8 行；门禁/vue-tsc/check:docs 全 0 |

| 2026-10-12 (dev-20261012-043) | att-dict-04-dev-20261012-043.md | ATT-DICT-04 停用资料类型单行过滤与历史兼容核查 |

| 2026-10-12 (dev-20261012-027) | att-v1b-02-dev-20261012-027.md | ATT-V1B-02 报价列表公共附件接入与后续047范围交接 |

| dev-20261012-034 | att-v1b-09-draft-recovery-dev-20261012-034.md | ATT-V1B-09 续办：会话草稿恢复、队列隔离与空键清理、被动过期提示；保留原阻塞记录，真实浏览器/过期待验 |

| 2026-10-12 (dev-20261012-033) | att-v1b-08-requestkey-dev-20261012-033.md | ATT-V1B-08 内容指纹requestKey与无WebCrypto回退 |

| dev-20261012-024 | inquiry-attachment-type-and-display-dev-20261012-024.md | 询价单附件「可选类型/看类型/入口口径」实施：待绑定行加二级类型下拉(绑定时落 document_type)、docTypeLabel 改「一级｜二级」(真实字典/停用项过滤/未知回退/空=未分类)、展示名拼「二级类型 · 原名」、入口改文字按钮「分类/命名」、双入口文案区分；useAttachmentRefs PendingEntry 加类型+持久化；vue-tsc=0/门禁无新增；未 commit

| dev-20261012-028 | att-v1b-03-sales-order-dev-20261012-028.md | ATT-V1B-03：销售订单通用附件接入 AttachmentCenter——OrderForm 换组件+draftId 策略+bindPending(异常隔离)、ReviewDialog/GeneratePlanDialog→upload-only、OrderDetailDrawer→readonly(CRLF 保持)、index 确认凭证弹窗→el-dialog 包 AttachmentCenter；vue-tsc/check:status-enums/check:docs 全 0；未 commit |

| dev-20261012-047 | att-v1b-47-quotation-attachment-dev-20261012-047.md | 报价单附件闭环：QuotationFormDialog 加附件分节+AttachmentCenter+暴露 bindPendingAttachments、QuotationDetailDialog 加只读、index 加 draftId 并在 submitForm 保存成功后 bindPending（关键发现：保存收尾在 index.vue 非 handleSubmit，按卡先报告再改）；vue-tsc/门禁/check:docs 全 0；未 commit |

| dev-20261013-012 | product-spec-snapshot-acceptance-dev-20261013-012.md | 发布快照 P4：历史缺项核证与整套不可变性验收 |
| dev-20261018-022 | sample-order-alignment-audit-dev-20261018-022.md | 只读核查：A 新建产品残留/归属——主路径不存在；发现归属未回填+缺一致性校验（相邻边界：多产品编辑早退不重置）；B 复制重复落库——代码层不存在，运行时无样本、证据不足 |
| dev-20261023-022 | material-spec-attributes-dev-20261023-022.md | 物料规格属性化提案（§15 建表例外）：规格全库 77% 空、size 混入工艺词；新增品类属性定义/属性值两表 + spec_supplement，规格文本仍由属性生成后写回唯一口径；OTHER/耗材保留自由填写；存量反推只做预填 |
| dev-20261024-003 | material-master-target-model-dev-20261024-003.md | 物料主数据目标模型定稿：原则（原名称/原规格为唯一原始事实）、与原始方案 11 项对照、删6列加3列+2生成列、属性单轨、重新生成与归类闭环、name_path 分类名搜索；拆分为 006/007/008 三张实施卡 |

| dev-20261024-007 | material-drop-legacy-coverage-dev-20261024-007.md | 阶段 B 删六列覆盖清单与应用证据：307正式应用、跨模块适配、SQL冒烟与验证 |
| dev-20261026-009 | material-spec-piece-unit-rule-dev-20261026-009.md | 计件材料「规格及模数」口径统一：计件（无尺寸无跳距、模数1）改打「规格+N个/PCS」；收敛为 utils/materialSpec 单一实现，作业规范/BOM打印/定版三处同源 |

| dev-20261106-013 | system-full-process-e2e-plan-dev-20261106-013.md | 从零业务数据全模块E2E方案：打样缺料、多轮样品、量产交付结算、异常恢复、覆盖矩阵与证据门禁；执行任务dev-20261106-014计划2026-11-09开始，环境待定、测试未执行 |

| dev-20261107-002 | xinxintai-material-import-dev-20261107-002.md | 鑫信泰6条材料转换PET/保护膜两份系统模板xlsx；原值保留，M2字典及尺寸型号待核对，未预检未导入 |

| dev-20261107-007 | chengxingguang-led-import-dev-20261107-007.md | 成兴光LED原11行去重8条全部导入：关闭规格必填后经现有前端代理重检并导入剩3条；原规格保留备注，前5条封装推断仍待确认，交付待审核 |

| dev-20261107-010 | chengyiguang-material-import-dev-20261107-010.md | 诚亿光41条按用户品牌确认全部预检导入：LED30/电容1/电阻10，原型号规格工艺保留且不推定封装，库存不变；供应商仅名称未关联ID，待审核 |

| dev-20261107-011 | guanchang-material-import-dev-20261107-011.md | 贯昌17条板材已预检导入：PC5/压克力12，品牌非必填留空，尺寸按系统默认mm并核对厚度顺序；逐行查库/API回查、库存不变，供应商仅名称未关联ID |

| dev-20261117-002 | purchase-processing-disposition-dev-20261117-002.md | 采购加工终端按需建档与独立处置事实：新表准入、兼容、幂等/损耗结算与验证边界 |

| dev-20261207-003 | film-version-foundation-dev-20261207-003.md | 菲林版本基础：film_master 每产品唯一、film_version 发布后不可变并靠生成列保证每主档唯一已发布；迁移 455 回填旧档案（多档案留草稿）、freezeVersion 只按显式版本冻结供 004/005；19 项定向测试全过，455 未在目标库执行 |

| dev-20261213-010 | semi-finished-warehouse-field-spec-dev-20261213-010.md | 半成品仓与台账字段方案：半成品仓 WH03 已存在、类别=标准工序、档案按机种×工序自动建、入库节点=工单完工+停工、库位只存ID并预留框号、成本暂不核算；只出方案未改代码 |

| dev-20261216-024 | confirmation-snapshot-hash-fix-dev-20261216-024.md | 确认书快照 JSON→LONGTEXT 修复哈希校验失败；迁移 531 重算历史 sha256（当前 0 行）；真实 MySQL 临时表 3 用例与定向 50 测通过 |

| dev-20261216-035 | new-product-draft-unify-dev-20261216-035.md | 新建产品入口统一到销售订单的完整产品草稿弹窗：报价/打样新建走同一组件与 addProduct 建档，报价产品选择改远程搜索并去掉产品名称行必填，删除旧封装组件；询价未改 |

| dev-20261222-022 | film-spec-co-plate-pending-dev-20261222-022.md | 菲林规范新建/未保存色版行支持共版：可选已有色版库或本弹窗其他新行，随建档/草稿保存同事务写入；后端双字段、前端待定目标与选择器本表单候选，定向测试通过 |
