# 刀模必须关联已建档产品（一阶段：后端）

任务码：dev-20261205-022；2026-12-05；执行者 lead；用户口径「开工」。

## 口径（用户 2026-12-05 确认）

1）机种与产品是一对一且固定（`product.machine_model` 唯一），机种号确定即产品确定。
2）新建刀模必须关联已建档产品，选不到就不让保存。
3）存量机种尚未建档，只保留机种号；产品建档后由**操作员**在刀模管理手动关联，系统不自动回填、不批量补数。
4）只有关联了产品的刀模才是有效刀模；只有机种号的是“待关联”，不能领用。

## 已实现（后端）

1）`EngineeringResourceService.saveDie`：新建时校验每个机种号都已有产品档案（缺失时报“机种未建档，请先在产品档案建产品：AD-001”并回滚），空机种号直接拒绝；编辑沿用原口径不误伤存量。
2）新增 `POST /engineering/resources/dies/{id}/products`（关联，同机种号行回填 product_id、无行则新增）与 `POST /engineering/resources/dies/{id}/products/{productId}/unlink`（只清 product_id，机种号保留为待关联）；两者都先锁刀模行并写 `engineering_resource_maintenance`（LINK_PRODUCT / UNLINK_PRODUCT），可追溯谁在何时关联了哪个产品。
3）列表读模型增加 `is_effective`（存在 active 且已绑产品的关联）与 `effective` 筛选参数；`GET /dies?effective=true|false`。
4）领用拦截：在状态、在借、数量校验之后判有效刀模，未关联产品直接拒绝（“刀模未关联已建档产品，不是有效刀模，不能领用”）。
5）`jjx-web/src/api/engineering/resource.ts`：补 `effective` 参数、`associateDieProducts`、`unlinkDieProduct`，供页面接入。

## 验证

1）后端编译与测试编译通过（JDK 21 + Maven）。
2）`EngineeringDieListTest` 9/9（新增 4 例：有效标记与筛选、领用拦截、新建校验与 product_id 落库、操作员关联/解除与履历），真实随机隔离 schema。
3）`EngineeringDieUsageServiceTest` 10/10（MySQL 临时表夹具补临时关联表与已绑产品行；mock 用例补有效刀模桩）。
4）`npx vue-tsc --noEmit` 退出 0。

## 前端阻塞（未实现页面）

`jjx-web/src/views/engineering/resource/index.vue` 存在其他会话未提交的在制改动（976 增/275 删，mtime 14:45，HEAD 仍停在 397b4cfe）。按单一写者规则本任务未触碰该文件，以下页面能力待该文件释放后补：

1）新建/编辑刀模：机种改为“选择已建档产品”，旁挂“去建产品”。
2）刀模行增加「关联产品」动作（搜索产品、关联、解除）。
3）列表增加“有效/待关联”标识与筛选。

## 遗留

1）页面三处未实现，见上节；后端接口已就绪。
2）未启停服务、未做页面运行态验证。
3）637 个冲突机种与本次无关，仍按另卡订正源表。
