# BOM 未关联物料整行标红（快速模式导入/手工原文）（dev-20261205-004）

2026-12-05。Owner 口径：快速模式导入的数据（含生产BOM草稿方案投入物料），没关联物料档案的行整行标红；常规模式出现同类未关联行同样处理；新增空行也标红；红色只提示，不改变草稿保存规则。

## 现状与证据

1）快速模式导入：`BomFormDialog.applyLayoutImport` 把 Excel 父行加入产品BOM明细，子料存入 `layoutMaterialDrafts` 并显示为「制造BOM投入草稿」；材料列允许暂空，导入行通常只有原文、`materialId=0`。
2）`BomItemEditor.rowClassName` 原来只处理校验错误、待移除、单位不一致与全量同步的黄行提示，未关联行没有样式。
3）生产BOM窗口 `ManufacturingBomItemTable` 原来只对单位不一致标红（`bom-row-error`），未关联行只在保存校验时报「第N行请选择投入物料」。

## 实现

1）`jjx-web/src/components/BomItemEditor.vue`：新增 `isMaterialUnlinked`（`materialId<=0` 即未关联）与 `draftRowClassName`；`rowClassName` 顺序改为 校验错误 > 待移除 > 未关联（`bom-row-unlinked`）> 单位不一致 > 全量同步提示；制造BOM投入草稿子表绑定 `draftRowClassName`。
2）样式：`.bom-item-table` 内 `tr.bom-row-unlinked > td` 红底（#fef0f0）+ 红字，左侧红边；展开的草稿子表同样命中。
3）`jjx-web/src/views/product/bom/components/ManufacturingBomItemTable.vue`：`rowClassName` 未关联优先返回 `bom-row-unlinked`，否则单位不一致仍为 `bom-row-error`，并补同款红行样式。
4）红色只在前端展示，不进入提交 payload，不改变 `validateItems`/`validateDraft`：未关联仍允许存草稿，保存提示沿用原规则。

边界：快速模式「排版导入草稿」预览表未改。它只是加入草稿前的纯文本预览，此时还没有关联动作，整表标红会变成噪音；加入 BOM 草稿后的实际行才标红。

## 验证

1）定向 Vitest：`BomItemEditor.spec.ts` + `manufacturingBomDialog.spec.ts` → 2 files / 93 tests 全过；`bomFormManufacturing.spec.ts` → 29 tests 全过。
2）vue-tsc、check:docs、git diff --check 结果见提交前记录。
3）未验证：浏览器实点（本次未启停任何服务）。

## 遗留

无。标红只覆盖 BOM 编辑表与生产BOM投入表；审核页 `BomItemReviewTable` 仍用原有「未关联」标签，不在本次口径内。
