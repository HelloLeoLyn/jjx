# 刀模管理模块现状与业内对标核查

- 日期：2026-12-02
- 任务：dev-20261202-007（由用户「分析刀模管理模块功能，对齐业内查了什么」触发；随后用户定 1A/2/3）
- 性质：只读核查 + 文档更正；代码小修在 dev-20261202-006，领用/归还台账在 dev-20261202-008
- 结论一句话：模块是「台账 + 状态机 + 产品关联 + 导入导出」，业内最核心的**寿命冲次**和**领用/归还**都还没有；仓库此前没有刀模的行业对标文档，本文补外部对标与差距清单。

## 模块现状（2026-12-02 实查）

| 项 | 事实 | 证据 |
|---|---|---|
| 承载表 | `engineering_die`（die_no 唯一；用途/规格/版本/数量/库位/入库日期/状态/备注/predecessor_id） | 备份 `jjx-docs/sql/backups/jjx_erp_db_backup_20261202-0948.sql` 表结构 |
| 数据量 | 12,134 行，全部 del_flag=0 | `SELECT COUNT(*) FROM engineering_die` |
| 状态分布 | 可用 10,550 / 报废 1,044 / 停用 527 / 维护中 13 | 同上，GROUP BY status |
| 产品关联 | **0 条**（engineering_resource_product_rel 中 resource_type=DIE 且 is_active=1） | 只读查询 |
| 维护履历 | **0 条**（engineering_resource_maintenance 中 resource_type=DIE） | 只读查询 |
| 页面 | 工程管理 → 刀模管理（menu 375），`views/engineering/resource/index.vue` 的 DIE tab | sys_menu + 路由名 EngineeringDieResource |
| 接口 | 列表/保存/维护动作/导入模板/导入/产品关联/维护履历 | EngineeringResourceController |
| 外部引用 | 齐套只给「刀模不可用」提示、不拦截；产品作业规范的刀模位置是手填文本 | PrintKitService#dieWarnings；ProductWorkSpecPanel#dieMap |

判断：数据只有老台账导入的编号、名称和状态，产品关联与维护动作上线后**从未使用**；模块当前实际是「可查询的刀模清单」，不是可运营的工装管理。

## 业内查了什么

本次检索的是模具/刀模管理（含包装印刷模切）的公开资料，不是 ISO 合规认证，也不能据此说某一种页面是唯一标准。

| 来源 | 业内做法 | 落点 |
|---|---|---|
| 铸造模具智能管理系统 架构指南（团体标准） | 模具寿命（模次）、维修/保养申请→审批→寿命更新→统计分析 | 寿命与维保闭环 |
| CN111932393A 模具管理软件系统及软件产品 | 领用/归还闭环，归还时按实际加工件数扣减剩余寿命并回写台账 | 借还 + 寿命扣减 |
| CN117252358A 模具管理系统及方法 | 累计模次达到阈值触发保养项目、留保养档案 | 阈值预警 |
| BOBST Connect Tool Management（包装印刷） | 刀模接入、性能跟踪、维护与再订购 | 刀模作为资产对象，不止台账 |
| 模具仓库管理规定（行业文章） | 编码规则、出入库/借用、保养与报废标准、条码/RFID 全生命周期追溯 | 编码、借用、扫码 |

共性要素：唯一编码台账、状态生命周期、寿命计数、领用/归还、保养维修（申请/审批/记录）、报废/重做替代关系、存放库位、与产品/工单/机台关联、报表预警。行业把「刀模」当**可损耗资产**管理，核心指标是剩余寿命，不是静态清单。

## 差距（按影响排序）

1）寿命/冲次：表与代码都没有字段，报工也不累加；无法判断何时保养/重做/报废。
2）领用/归还：没有借用实体；老台账 447 行借还流水未导入，谁在何时把哪把刀模用到哪张工单查不到。
3）工单/路线绑定：工艺路线工序与工单报工都没有刀模字段；齐套只提示不拦截，实际使用次数无从统计。
4）库位双真源：产品作业规范里的「刀模位置」是按 BOM 材料行手填文本（work_spec_json.dieLocation），不读刀模台账的 location；原手册「刀模位置 = 库位」与实现不符，本次更正。
5）共用关系是备注文本：1,913 条「共用 X」写在 remark，不可查询、不可校验。
6）编号口径：die_no 沿用客户编号（JST-412 等），不是内部资产编号；跨客户同号风险靠「共用」备注承载。
7）UI/状态机（已在 dev-20261202-006 修）：列表无状态筛选、不显示规格、无导出；已重做的旧刀模仍可被接口恢复为可用。

## 本次更正

1）`jjx-docs/specs/tooling-mold-spec.md`：标注未实施（`production_tooling` 表、接口、页面均不存在），避免后来者按旧方案找代码。
2）`jjx-docs/design/biz-flow-full.md`、`biz-flow-full-bom.md`：工装模具档案行改为实际页面（`views/engineering/resource/index.vue`），删除不存在的 `views/production/tooling` 指引。
3）`jjx-docs/guides/product-engineering-module-user-manual-20261009.md` 及 `jjx-docs/word/` 同名副本：菜单路径改为「工程管理 → 刀模管理 / 网版作业」；「刀模位置 = 库位」改为手填文本、与台账不同源。
4）代码小修：见 dev-20261202-006 提交。

## 遗留与未核实

- 447 行刀模借还流水仍未导入；源《刀模存放登记表1.xlsx》不在仓库，需用户提供后才能导入。
- 导出功能未做运行态与 12,134 行实表实测（仅编译与单测）。
- 本次未改任何业务数据；产品关联 0 条、维护履历 0 条是现状事实，不是删除造成。

## 来源

- https://www.ttbz.org.cn/upload/file/20220914/6379876353527287477544031.docx
- https://patents.google.com/patent/CN111932393A/en
- https://patents.google.com/patent/CN117252358A/zh
- https://www.bobst.com/mnen/news/detail/article/1719810601-bobst-announces-bobst-connect-in-the-southeast-asia-pacific-market-shaping-the-future-of-the-packaging-world/
- https://content.qingflow.com/article/result/article2026_42880.html
