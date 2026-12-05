# 刀模必须关联已建档产品

任务码：dev-20261205-022；2026-12-05；执行者 lead；用户口径「开工」「现在开工」。

## 口径（用户 2026-12-05 确认）

1）机种与产品是一对一且固定（`product.machine_model` 唯一），机种号确定即产品确定。
2）新建刀模必须关联已建档产品，选不到就不让保存。
3）存量机种尚未建档，只保留机种号；产品建档后由**操作员**在刀模管理手动关联，系统不自动回填、不批量补数。
4）只有关联了产品的刀模才是有效刀模；只有机种号的是“待关联”，不能领用。

## 后端

1）`EngineeringResourceService.saveDie`：新建时校验每个机种号都已有产品档案（缺失时报“机种未建档，请先在产品档案建产品：AD-001”并回滚），空机种号直接拒绝；编辑沿用原口径不误伤存量。
2）`POST /engineering/resources/dies/{id}/products`（关联：同机种号行回填 product_id、无行则新增）与 `POST /engineering/resources/dies/{id}/products/{productId}/unlink`（只清 product_id，机种号保留为待关联）；两者先锁刀模行并写 `engineering_resource_maintenance`（LINK_PRODUCT / UNLINK_PRODUCT）。
3）列表读模型增加 `is_effective` 与 `effective` 筛选（`GET /dies?effective=true|false`）。
4）领用拦截：状态、在借、数量校验之后判有效刀模，未关联产品直接拒绝。
5）`jjx-web/src/api/engineering/resource.ts`：补 `effective` 参数、`associateDieProducts`、`unlinkDieProduct`。

## 前端（刀模管理页）

1）刀模表新增「有效」列：已关联显示“有效”，否则显示“待关联”并带提示“不是有效刀模，不能领用”；筛选栏加“有效/待关联”下拉，列表与导出同口径传 `effective`。
2）新增/编辑刀模：原“关联机种号”（可自由输入未建档机种）改为“关联产品（机种号）”，只列出已建档产品；保存前要求至少选一个，并提示未建档机种先去产品档案建产品。
3）刀模行动作新增「关联产品」：弹窗列出该刀模现有关系（机种号、产品、已关联/待关联），可按产品搜索并关联、可解除；每次操作写维护履历，完成后刷新列表。
4）「领用」按钮仅在有效刀模上显示（后端同样拦截，双保险）。

## 处理在制文件的说明

`jjx-web/src/views/engineering/resource/index.vue` 工作区存在他方未提交改动（整页格式化 + 机种号列前移，976 增/275 删，14:45 起未变动，无活动任务卡认领）。为不丢失该改动并让功能 diff 可审查，先原样单独提交 `393069f4`，再在其上实现本任务功能。

## 验证

1）后端：`mvn` 编译与测试编译通过；`EngineeringDieListTest` 9/9（新增有效标记与筛选、领用拦截、新建校验与 product_id 落库、操作员关联/解除与履历）；`EngineeringDieUsageServiceTest` 10/10（MySQL 临时表夹具补临时关联表与已绑产品行，mock 用例补有效刀模桩）。
2）前端：`npx vitest run src/views/engineering/resource` 6 个文件 28 项通过（新增 `dieProductLink.spec.ts` 5 项）；`npx vue-tsc --noEmit` 退出 0；`check:status-enums`、`check:docs` 通过。
3）未做浏览器运行态验证；未启停服务。

## 遗留

1）页面运行态未实测（未重启/未构建服务端），需用户在运行环境点一遍：新建选产品、关联产品、解除、待关联刀模无领用入口。
2）存量 6405 把刀模仍待关联，需等对应机种在产品档案建档后由操作员逐个关联；637 个冲突机种仍按另卡订正源表。
3）后续若重建刀模（DM 编号变化），已关联的 product_id 会随刀模一起重建，必须重新核对。
