# 新建产品入口统一到销售订单草稿弹窗（报价/打样对齐）

任务：dev-20261216-035；2026-12-16。触发：报价新增提示“第1行：请填写产品名称”，用户要求报价新增对齐销售新增，并把各单据的新建产品入口统一；内容以销售订单新增/编辑页面为准，询价单不做。

## 统一组件与口径

1）新公共弹窗 `src/components/ProductDraftDialog/index.vue`：由 `OrderProductDraftDialog.vue` 提升而来，直接复用产品管理的 `ProductFormContent` 草稿模式（客户锁定、编码要素、锁定序号预览、产品名称留空默认等于编码、确认回填完整草稿），标题/按钮文案参数化；订单、报价、打样三个入口都只调用它。
2）新 `src/composables/productDraftRow.ts`：`fillProductDraftRow` 统一回填（productCode、productName=弹窗名称或编码、客户物料号、规格、编码参数、productDraft），`clearProductRow` 统一清空；订单 `useOrderForm.applyNewProduct`、报价确认新建、打样确认新建共用。
3）`productRowIdentity.ts`：`duplicateOrderProduct`/`sameOrderProduct` 从订单 composables 移到公共 composables，报价选产品/新建产品时与订单同口径去重。
4）删除已无引用的 `OrderProductDraftDialog.vue`、`OrderProductCodeGenDialog.vue`、`QuotationCodeGenDialog.vue`、`ProductCodeGenDialog/index.vue`、`orderProductRules.ts`；报价验证器 `useQuotationValidation.ts` 去掉“请填写产品名称”行必填（产品编码仍需有）；报价行产品名称列移除，改为远程搜索的 `ProductSelector`（`status-scope="active"`，沿用报价可选未发布产品的口径）。
5）打样单：新建产品弹窗从 `ProductCodeGenDialog(show-product-name)` 换成同一个 `ProductDraftDialog`，回填走 `fillProductDraftRow`；询价单未改。

## 后端共用建档

1）新增 `com.jjx.product.service.ProductDraftFactory.fromForm`：把单据行字段 + 完整产品草稿整理成 `ProductDTO`（名称留空/等于预览编码时置空，让服务端按真实编码落名），订单、报价、打样共用。
2）`IProductService` 公开 `allocateOrderDraftSerials`（实现已有，保存时锁客户行串行取号），报价/打样无需新增依赖即可复用。
3）`SalesQuotationItem` 加非表字段 `productDraft`（`@TableField(exist=false)`），`SampleOrderCreateDTO.Item` 加 `productDraft`；报价 `validateCustomerProducts` 对“未选产品 + 有完整草稿”行跳过预览编码匹配，`ensureDraftProducts` 对草稿行按 `allocateOrderDraftSerials` → `addProduct(draft)` 建档并回写产品档案编码/名称；打样创建明细同样处理，旧“只有编码”的 `ensureDraftProduct` 路径保留兼容。询价服务未改。
4）订单 `ensureProductIds` 的草稿整理改为调用 `ProductDraftFactory`，保存/取号/建档流程不变。

## 验证

- 前端：`quotationValidation.spec.ts`（21，含新增“行内新建产品回填名称与草稿/不再要求手工填名称”“选已有产品带出档案名称并清掉新建草稿”）、`useQuotationValidation.spec.ts`、`quotationCustomerSwitch.spec.ts`、`orderProductEntryParity.spec.ts`（19）、`orderProductDraft.spec.ts`、`orderProductRules.spec.ts`、`orderSourceParity.spec.ts`、`sampleCustomerSelector.spec.ts`、`sampleReturnSourceOrder.spec.ts` 共 89 个通过；`vue-tsc --noEmit` 仅既有 `ProductSpecDrawer.vue:513` 错误。
- 后端：`QuotationProductEntryTest` 19/19（新增完整草稿走 `allocateOrderDraftSerials` + `addProduct`、名称留空跟编码、产品档案名称覆盖、不回退 `ensureDraftProduct`）；`mvn -o -q -DskipTests compile` 通过。
- 未通过/未验证（均非本改动引入）：`OrderProductEntryParityTest` 13 项因 `OrderServiceImpl.asyncEventOutbox` 未注入（dev-20261215-003 新字段，测试构造未同步）、`SampleReturnSourceOrderTest` 2 项因“当前轮次缺少唯一归档方案”（c089870ff 之后）失败；`orderAttachmentParity.spec.ts` 4 项在 `showProductNumberResults`（dev-20261214-003）等待弹窗确认处超时。浏览器实际页面与运行态未验；前端 dev server 未重启（Vite 热更新可加载改动）。

## 遗留

1）询价单的“新建产品”仍是内嵌编码器 + 名称手工必填，按用户决定本次不做。
2）`OrderProductEntryParityTest`/`SampleReturnSourceOrderTest`/`orderAttachmentParity.spec.ts` 的存量失败需各自任务补测试注入或补弹窗确认步骤，本卡未改。
3）旧报价/打样已存明细的 `productDraft` 不落库，编辑回显仍取产品档案；仅新建时提交草稿。
