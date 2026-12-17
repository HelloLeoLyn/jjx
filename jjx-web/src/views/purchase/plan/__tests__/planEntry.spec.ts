import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { shallowMount, flushPromises } from '@vue/test-utils'
import Plan from '../index.vue'
import { getReferencePrices } from '@/api/purchase/planEntry'
import { PurchasePlanSchemeStatusEnum as SchemeStatus } from '@/enums/purchase/plan'
const mocks = vi.hoisted(() => ({
  suggestions: vi.fn(),
  material: vi.fn(),
  units: vi.fn(),
  preview: vi.fn(),
  batch: vi.fn(),
  search: vi.fn(),
}))
vi.mock('@/utils/request', () => ({ default: { get: vi.fn(), post: vi.fn() } }))
vi.mock('@/api/purchase/order', () => ({ getPlanSuggestions: mocks.suggestions }))
vi.mock('@/api/purchase/planEntry', async (original) => ({
  ...(await original<typeof import('@/api/purchase/planEntry')>()),
  getPlanMaterial: mocks.material,
  getPlanUnits: mocks.units,
  previewPlanScheme: mocks.preview,
  getReferencePrices: vi.fn().mockResolvedValue({data:{}}),
}))
vi.mock('@/api/inventory/alert', () => ({ alertApi: { batchProcess: mocks.batch } }))
vi.mock('@/api/inventory/material', () => ({ materialApi: { search: mocks.search } }))
vi.mock('vue-router', () => ({ useRoute: () => ({ query: {} }) }))
vi.mock('@/views/purchase/order/components/OrderFormDialog.vue', () => ({
  default: { props: ['visible', 'planSeed'], template: '<div />' },
}))
vi.mock('@/components/Selector/SupplierSelector.vue', () => ({ default: { template: '<div />' } }))
vi.mock('@/components/inventory/MaterialDetailDialog.vue', () => ({
  default: { template: '<div />' },
}))
const material = {
  materialId: 110,
  materialCode: 'AUX000106',
  materialName: '3M 9080',
  supplierMaterialName: '供应商品名',
  materialSpec: '195mm*50000mm',
  unit: '㎡',
  supplierId: 16,
  supplierName: '供应商',
  allowedUnits: ['㎡', 'ROLL', 'M', 'PCS'],
  rollWidthMm: 195,
  rollLengthM: 50,
  pieceWidthMm: 195,
  pieceLengthMm: 50000,
  archiveWidthMm: 195,
  archiveLengthMm: 50000,
  currentStock: 9.75,
  availableStock: 8,
  inTransit: 19.5,
}
let wrappers: ReturnType<typeof shallowMount>[] = []
function mount() {
  const w = shallowMount(Plan)
  wrappers.push(w)
  return { w, vm: w.vm as any }
}
async function addRoll(vm: any) {
  vm.openAdd()
  vm.addMaterialId = 110
  await vm.selectMaterial(110)
  vm.draft.purchaseUnit = 'ROLL'
  vm.draft.purchaseQuantity = 2
  await vm.confirmAddMaterial()
}
beforeEach(() => {
  vi.clearAllMocks()
  mocks.suggestions.mockResolvedValue({ data: [] })
  mocks.material.mockResolvedValue({ data: material })
  mocks.units.mockResolvedValue({
    data: [
      { value: '㎡', label: '㎡' },
      { value: 'ROLL', label: '卷' },
      { value: 'PCS', label: '片' },
    ],
  })
  mocks.batch.mockResolvedValue({})
  mocks.preview.mockImplementation(async (request) => {
    const row = request.item
    const quantity = row.purchaseUnit === 'ROLL' ? 19.5 : row.purchaseQuantity
    const same = row.materialId === request.sourceMaterialId
    return {
      data: {
        item: {
          ...row,
          quantity,
          priceUnit: row.priceUnit || row.unit,
          priceQuantity: row.purchaseUnit === 'ROLL' ? 19.5 : row.purchaseQuantity,
        },
        supplierName: row.supplierName || '供应商',
        status: !same
          ? SchemeStatus.NEEDS_CONFIRMATION.value
          : request.supplierId
            ? SchemeStatus.READY.value
            : SchemeStatus.UNARRANGED.value,
        coveredQuantity:
          same && request.demandQuantity != null
            ? Math.min(quantity, request.demandQuantity)
            : null,
        remainingQuantity:
          same && request.demandQuantity != null
            ? Math.max(request.demandQuantity - quantity, 0)
            : null,
        message: same ? '同料试算' : '待技术确认，不能生成替代采购单',
      },
    }
  })
})
afterEach(() => {
  wrappers.forEach((w) => w.unmount())
  wrappers = []
})
describe('采购计划数量与订单核对', () => {
  it('参考采购价保留按卷含税口径，不在浏览器将面积乘单价', async()=>{
    const {vm}=mount();await flushPromises();const row=vm.baseRow(material);row.quantity=366;row.unitPrice=0;row.amount=0
    vi.mocked(getReferencePrices).mockResolvedValueOnce({data:{'110':{lastPrice:100,lastPriceUnit:'ROLL',lastPriceTaxInclusive:true,lastTaxRate:13}}} as any)
    await vm.loadReferencePrices([row]);expect(row).toMatchObject({unitPrice:100,priceUnit:'ROLL',priceTaxInclusive:true,taxRate:13,amount:0})
  })
  it('缺少主要供应商时可选择本次供应商；不写物料档案且保留原需', async () => {
    mocks.suggestions.mockResolvedValue({
      data: [
        {
          ...material,
          supplierId: undefined,
          supplierName: '',
          suggestQuantity: 10.5,
          sourceAlertId: 7,
        },
      ],
    })
    mocks.material.mockResolvedValue({
      data: { ...material, supplierId: undefined, supplierName: '' },
    })
    const { vm } = mount()
    await flushPromises()
    await vm.openEdit(vm.planRows[0])
    expect(vm.draftPreview.status).toBe(SchemeStatus.UNARRANGED.value)
    await vm.confirmAddMaterial()
    expect(vm.planRows[0].procurement).toBeUndefined()
    vm.selectSchemeSupplier({ supplierId: 16, supplierName: '本次供应商' })
    await flushPromises()
    await vm.confirmAddMaterial()
    expect(vm.planRows[0]).toMatchObject({
      materialId: 110,
      demandQuantity: 10.5,
      sourceAlertIds: [7],
      supplierId: 16,
    })
    expect(vm.planRows[0].procurement.status).toBe(SchemeStatus.READY.value)
    expect(mocks.batch).not.toHaveBeenCalled()
  })
  it('换物料保留原需及预警来源，只保留待确认方案，不生成订单或抵扣缺口', async () => {
    mocks.suggestions.mockResolvedValue({
      data: [{ ...material, suggestQuantity: 10.5, sourceAlertId: 7 }],
    })
    const { vm } = mount()
    await flushPromises()
    await vm.openEdit(vm.planRows[0])
    mocks.material.mockResolvedValueOnce({
      data: {
        ...material,
        materialId: 354,
        materialCode: 'RM000350',
        materialSpec: '1000mm*50000mm',
      },
    })
    await vm.selectMaterial(354)
    expect(vm.sourcePlan.materialId).toBe(110)
    expect(vm.draftPreview.status).toBe(SchemeStatus.NEEDS_CONFIRMATION.value)
    await vm.confirmAddMaterial()
    const row = vm.planRows[0]
    expect(row).toMatchObject({ materialId: 110, demandQuantity: 10.5, sourceAlertIds: [7] })
    expect(row.procurement).toMatchObject({
      status: SchemeStatus.NEEDS_CONFIRMATION.value,
      coveredQuantity: null,
      remainingQuantity: null,
      purchase: { materialId: 354 },
    })
    vm.handleSelectionChange([row])
    await vm.handleConfirmPlan()
    expect(vm.groupReady(vm.confirmGroups[0])).toBe(false)
    await vm.startGroup(vm.confirmGroups[0])
    expect(vm.orderVisible).toBe(false)
    expect(mocks.batch).not.toHaveBeenCalled()
    expect(vm.exportRows()[0].物料编码).toBe('AUX000106')
    expect(vm.exportRows()[0].采购安排).toContain('RM000350')
  })
  it('取消候选规格不覆盖已采用的供应商、数量或原需求', async () => {
    const { vm } = mount()
    await flushPromises()
    await addRoll(vm)
    const before = JSON.stringify(vm.planRows[0])
    await vm.openEdit(vm.planRows[0])
    mocks.material.mockResolvedValueOnce({ data: { ...material, materialId: 354 } })
    await vm.selectMaterial(354)
    vm.selectSchemeSupplier({ supplierId: 17, supplierName: '候选供应商' })
    vm.showAddMaterial = false
    vm.invalidateDraft()
    await flushPromises()
    expect(JSON.stringify(vm.planRows[0])).toBe(before)
  })
  it('输入尚未失焦就改变时，旧试算响应也不能恢复旧数量或可采用状态', async () => {
    const { vm } = mount()
    await flushPromises()
    vm.openAdd()
    await vm.selectMaterial(110)
    let resolve!: (result: any) => void
    mocks.preview.mockReturnValueOnce(
      new Promise((done) => {
        resolve = done
      })
    )
    const old = vm.calculateDraft()
    vm.draft.purchaseQuantity = 77
    resolve({
      data: {
        item: { ...vm.draft, purchaseQuantity: 1, quantity: 1 },
        status: SchemeStatus.READY.value,
      },
    })
    await old
    expect(vm.draft.purchaseQuantity).toBe(77)
    expect(vm.draftPreview).toBeUndefined()
  })
  it('下单前供应商校核失败时撤销旧可采用状态，覆盖量回到未知', async () => {
    const { vm } = mount()
    await flushPromises()
    await addRoll(vm)
    vm.handleSelectionChange(vm.planRows)
    mocks.preview.mockRejectedValue(new Error('供应商已停用'))
    await vm.handleConfirmPlan()
    expect(vm.planRows[0].procurement).toMatchObject({
      status: SchemeStatus.UNARRANGED.value,
      coveredQuantity: null,
      remainingQuantity: null,
    })
    await vm.startGroup(vm.confirmGroups[0])
    expect(vm.orderVisible).toBe(false)
    expect(mocks.batch).not.toHaveBeenCalled()
  })
  it('已采用的本次供应商不会被档案刷新覆盖，金额和覆盖直接采用服务端结果', async () => {
    const { vm } = mount()
    await flushPromises()
    await addRoll(vm)
    mocks.material.mockResolvedValue({
      data: { ...material, supplierId: 3, supplierName: '档案默认供应商' },
    })
    await vm.refreshContext(vm.planRows[0])
    expect(vm.planRows[0].supplierId).toBe(16)
    await vm.openEdit(vm.planRows[0])
    expect(vm.draft.supplierId).toBe(16)
    mocks.preview.mockResolvedValueOnce({
      data: {
        item: { ...vm.draft, amount: 200, taxAmount: 26 },
        supplierName: '供应商',
        status: SchemeStatus.READY.value,
        coveredQuantity: null,
        remainingQuantity: null,
        message: '服务端结果',
      },
    })
    await vm.confirmAddMaterial()
    expect(vm.purchaseItem(vm.planRows[0])).toMatchObject({ amount: 200, taxAmount: 26 })
  })
  it('本次预计到货独立于原需求日期，并带入分组订单和打印快照', async () => {
    mocks.suggestions.mockResolvedValue({
      data: [{ ...material, suggestQuantity: 10.5, needDate: '2026-11-20', sourceAlertId: 7 }],
    })
    const { vm } = mount()
    await flushPromises()
    await vm.openEdit(vm.planRows[0])
    vm.expectedDeliveryDate = '2026-11-23'
    await vm.confirmAddMaterial()
    vm.handleSelectionChange(vm.planRows)
    await vm.handleConfirmPlan()
    await vm.startGroup(vm.confirmGroups[0])
    expect(vm.planRows[0].needDate).toBe('2026-11-20')
    expect(vm.orderSeed.expectedDeliveryDate).toBe('2026-11-23')
    expect(vm.exportRows()[0].采购安排).toContain('2026-11-23')
  })
  it('预警小数需求原样保留，档案补基本单位；不再取整或补成1', async () => {
    mocks.suggestions.mockResolvedValue({
      data: [{ ...material, unit: undefined, suggestQuantity: 0.156, sourceAlertId: 7 }],
    })
    const { vm } = mount()
    await flushPromises()
    expect(vm.planRows[0]).toMatchObject({
      demandQuantity: 0.156,
      purchaseQuantity: 0.156,
      quantity: 0.156,
      unit: '㎡',
      purchaseUnit: '㎡',
      sourceAlertIds: [7],
    })
  })
  it('添加卷材带出真实档案，调用后端换算并显示库存和在途', async () => {
    const { vm } = mount()
    await flushPromises()
    await addRoll(vm)
    expect(vm.purchaseItem(vm.planRows[0])).toMatchObject({
      purchaseQuantity: 2,
      purchaseUnit: 'ROLL',
      quantity: 19.5,
      unit: '㎡',
      currentStock: 9.75,
      inTransit: 19.5,
      supplierMaterialName: '供应商品名',
    })
    expect(mocks.preview).toHaveBeenLastCalledWith(
      expect.objectContaining({
        sourceMaterialId: 110,
        item: expect.objectContaining({
          materialId: 110,
          purchaseUnit: 'ROLL',
          purchaseQuantity: 2,
          rollLengthM: 50,
        }),
      })
    )
  })
  it('修改计划采购量不改变原始需求，取消编辑不改变原行', async () => {
    mocks.suggestions.mockResolvedValue({
      data: [{ ...material, suggestQuantity: 10.5, sourceAlertId: 7 }],
    })
    const { vm } = mount()
    await flushPromises()
    await vm.openEdit(vm.planRows[0])
    vm.draft.purchaseUnit = 'ROLL'
    vm.draft.purchaseQuantity = 2
    await vm.confirmAddMaterial()
    expect(vm.planRows[0].demandQuantity).toBe(10.5)
    expect(vm.purchaseItem(vm.planRows[0])).toMatchObject({ purchaseQuantity: 2, quantity: 19.5 })
    await vm.openEdit(vm.planRows[0])
    vm.draft.purchaseQuantity = 99
    vm.showAddMaterial = false
    vm.invalidateDraft()
    expect(vm.purchaseItem(vm.planRows[0]).purchaseQuantity).toBe(2)
  })
  it('同物料不同采购单位不能直接累加', async () => {
    const { vm } = mount()
    await flushPromises()
    await addRoll(vm)
    await addRoll(vm)
    expect(vm.planRows).toHaveLength(1)
    expect(vm.purchaseItem(vm.planRows[0]).quantity).toBe(19.5)
    expect(vm.showAddMaterial).toBe(true)
  })
  it('换算失败保留草稿且不加入计划', async () => {
    const { vm } = mount()
    await flushPromises()
    vm.openAdd()
    await vm.selectMaterial(110)
    mocks.preview.mockRejectedValueOnce(new Error('卷数必须为整数'))
    vm.draft.purchaseUnit = 'ROLL'
    vm.draft.purchaseQuantity = 0.5
    await vm.confirmAddMaterial()
    expect(vm.planRows).toHaveLength(0)
    expect(vm.draft.purchaseQuantity).toBe(0.5)
    expect(vm.draft.pricingError).toContain('整数')
  })
  it('迟到的物料读取不覆盖新选择的物料', async () => {
    let resolve!: (r: any) => void
    mocks.material.mockReturnValueOnce(new Promise((done) => (resolve = done)))
    const { vm } = mount()
    await flushPromises()
    vm.openAdd()
    const old = vm.selectMaterial(110)
    mocks.material.mockResolvedValueOnce({
      data: { ...material, materialId: 354, materialCode: 'RM000350' },
    })
    await vm.selectMaterial(354)
    resolve({ data: material })
    await old
    expect(vm.draft.materialId).toBe(354)
  })
  it('迟到的换算结果不覆盖最新采购数量', async () => {
    const { vm } = mount()
    await flushPromises()
    vm.openAdd()
    await vm.selectMaterial(110)
    let resolve!: (r: any) => void
    mocks.preview.mockReturnValueOnce(new Promise((done) => (resolve = done)))
    vm.draft.purchaseQuantity = 2
    const old = vm.calculateDraft()
    vm.draft.purchaseQuantity = 3
    await vm.calculateDraft()
    resolve({
      data: {
        item: { ...material, purchaseQuantity: 2, quantity: 2 },
        status: SchemeStatus.READY.value,
      },
    })
    await old
    expect(vm.draft.quantity).toBe(3)
  })
  it('关闭添加窗口后迟到响应失效', async () => {
    const { vm } = mount()
    await flushPromises()
    vm.openAdd()
    let resolve!: (r: any) => void
    mocks.material.mockReturnValueOnce(new Promise((done) => (resolve = done)))
    const old = vm.selectMaterial(110)
    vm.showAddMaterial = false
    vm.invalidateDraft()
    resolve({ data: material })
    await old
    expect(vm.draft).toBeUndefined()
  })
  it('库存读取失败显示未知，不伪装成0', async () => {
    mocks.suggestions.mockResolvedValue({ data: [{ ...material, suggestQuantity: 1 }] })
    mocks.material.mockRejectedValue(new Error('offline'))
    const { vm } = mount()
    await flushPromises()
    expect(vm.planRows[0].currentStock).toBeNull()
    expect(vm.quantityLabel(null, '㎡')).toBe('—')
    expect(vm.planRows[0].contextError).toBeTruthy()
  })
  it('核对订单只预填，不提前创建订单或处理预警，取消保留计划', async () => {
    mocks.suggestions.mockResolvedValue({
      data: [{ ...material, suggestQuantity: 10.5, sourceAlertId: 7 }],
    })
    const { vm } = mount()
    await flushPromises()
    vm.handleSelectionChange(vm.planRows)
    await vm.handleConfirmPlan()
    await vm.startGroup(vm.confirmGroups[0])
    expect(vm.orderVisible).toBe(true)
    expect(vm.orderSeed.items[0]).toMatchObject({
      quantity: 10.5,
      purchaseQuantity: 10.5,
      unit: '㎡',
    })
    expect(vm.orderSeed.items[0].purchaseRemark).toContain('数量 10.5')
    expect(mocks.batch).not.toHaveBeenCalled()
    vm.orderVisible = false
    expect(vm.planRows).toHaveLength(1)
  })
  it('订单成功后才移除覆盖行并关联预警；失败可重试关联且不重复下单', async () => {
    mocks.suggestions.mockResolvedValue({
      data: [{ ...material, suggestQuantity: 10.5, sourceAlertId: 7 }],
    })
    mocks.batch.mockRejectedValueOnce(new Error('offline'))
    const { vm } = mount()
    await flushPromises()
    vm.handleSelectionChange(vm.planRows)
    await vm.handleConfirmPlan()
    await vm.startGroup(vm.confirmGroups[0])
    await vm.handleOrderSaved({ orderNo: 'PO-TEST', items: [{ ...material, quantity: 19.5 }] })
    expect(vm.planRows).toHaveLength(0)
    expect(vm.pendingAlert.relatedOrderNo).toBe('PO-TEST')
    expect(mocks.batch).toHaveBeenCalledWith(
      expect.objectContaining({ alertIds: [7], materialIds: [110], relatedOrderNo: 'PO-TEST' })
    )
    await vm.retryAlertLink()
    expect(vm.pendingAlert).toBeUndefined()
    expect(mocks.batch).toHaveBeenCalledTimes(2)
  })
  it('下单量不足需求时保留原始需求和计划，不解除预警', async () => {
    mocks.suggestions.mockResolvedValue({
      data: [{ ...material, suggestQuantity: 30, sourceAlertId: 7 }],
    })
    const { vm } = mount()
    await flushPromises()
    vm.handleSelectionChange(vm.planRows)
    await vm.handleConfirmPlan()
    await vm.startGroup(vm.confirmGroups[0])
    await vm.handleOrderSaved({ orderNo: 'PO-SMALL', items: [{ ...material, quantity: 19.5 }] })
    expect(vm.planRows[0]).toMatchObject({
      demandQuantity: 30,
      quantity: 30,
      linkedOrderNo: 'PO-SMALL',
    })
    expect(mocks.batch).not.toHaveBeenCalled()
  })
  it('原需求保留，BOM组默认整组进入采购方案；切到本料只生成原物料', async () => {
    const relation = {
      status: 'OK',
      sourceMaterialId: 1988,
      sourceMaterialCode: 'RM000001',
      sourceMaterialName: 'PET200',
      sourceMaterialSpec: '200*80mm',
      sourceUnit: 'PCS',
      sourceQuantity: 0.5,
      bomId: 4,
      bomCode: 'RM000001-MFG',
      bomVersion: 'V1.0',
      bomApproveStatus: 3,
      bomApproveStatusLabel: '已批准',
      leaves: [
        {
          materialId: 1989,
          materialCode: 'RM000002',
          materialName: 'PET200',
          specification: '200mm',
          unit: '㎡',
          quantity: 0.008,
          unitQuantity: 0.016,
          conversionFactor: 0.016,
          conversionText: '1 PCS = 0.016 ㎡',
          supplierId: 16,
          supplierName: '供应商',
          bomChainText: 'RM000001-MFG V1.0',
        },
      ],
    }
    mocks.suggestions.mockResolvedValue({
      data: [
        {
          materialId: 1988,
          materialCode: 'RM000001',
          materialName: 'PET200',
          materialSpec: '200*80mm',
          unit: 'PCS',
          supplierId: 16,
          supplierName: '供应商',
          suggestQuantity: 0.5,
          sourceAlertId: 7,
          reason: '样品单[SP7]缺料，建议补货',
          materialRelation: relation,
        },
      ],
    })
    const sourceMaterial = {
      ...material,
      materialId: 1988,
      materialCode: 'RM000001',
      materialName: 'PET200',
      materialSpec: '200*80mm',
      unit: 'PCS',
      supplierId: 16,
      supplierName: '供应商',
    }
    const parentMaterial = {
      ...material,
      materialId: 1989,
      materialCode: 'RM000002',
      materialName: 'PET200',
      materialSpec: '200mm',
      unit: '㎡',
      supplierId: 16,
      supplierName: '供应商',
    }
    mocks.material.mockImplementation(async (id: number) => ({
      data: id === 1988 ? sourceMaterial : parentMaterial,
    }))
    mocks.preview.mockImplementation(async (request: any) => {
      if (request.purchaseMode === 'group') {
        const items = (request.groupItems || []).map((groupItem: any) => ({
          supplierId: groupItem.supplierId,
          supplierName: groupItem.item.supplierName || '供应商',
          item: { ...groupItem.item, quantity: groupItem.item.purchaseQuantity },
          status: SchemeStatus.READY.value,
          message: 'BOM 组',
        }))
        return {
          data: {
            item: items[0]?.item,
            supplierName: items[0]?.supplierName,
            status: SchemeStatus.READY.value,
            coveredQuantity: 0.5,
            remainingQuantity: 0,
            message: '按母规格（BOM 组，1 个叶物料）',
            materialRelation: relation,
            items,
          },
        }
      }
      const row = request.item
      const quantity = Number(row.purchaseQuantity)
      const demand = Number(request.demandQuantity)
      return {
        data: {
          item: { ...row, quantity },
          supplierName: row.supplierName || '供应商',
          status: SchemeStatus.READY.value,
          coveredQuantity: Math.min(quantity, demand),
          remainingQuantity: Math.max(demand - quantity, 0),
          message: '同一物料（本料）',
          materialRelation: relation,
        },
      }
    })
    const { vm } = mount()
    await flushPromises()
    expect(vm.planRows[0]).toMatchObject({
      materialId: 1988,
      materialCode: 'RM000001',
      demandQuantity: 0.5,
      demandUnit: 'PCS',
    })
    expect(vm.planRows[0].purchaseMode).toBe('group')
    expect(vm.relationText(vm.planRows[0].materialRelation)).toContain('RM000002')
    expect(vm.relationText(vm.planRows[0].materialRelation)).toContain('BOM V1.0')
    expect(vm.relationText(vm.planRows[0].materialRelation)).toContain('1 PCS = 0.016 ㎡')
    await vm.openEdit(vm.planRows[0])
    await flushPromises()
    expect(vm.purchaseMode).toBe('group')
    expect(vm.draftGroupItems).toHaveLength(1)
    expect(vm.draftGroupItems[0]).toMatchObject({
      materialId: 1989,
      materialCode: 'RM000002',
      purchaseQuantity: 0.008,
      unit: '㎡',
    })
    expect(mocks.preview).toHaveBeenLastCalledWith(
      expect.objectContaining({
        sourceMaterialId: 1988,
        demandQuantity: 0.5,
        purchaseMode: 'group',
        groupItems: expect.arrayContaining([
          expect.objectContaining({ item: expect.objectContaining({ materialId: 1989 }) }),
        ]),
      })
    )
    await vm.confirmAddMaterial()
    expect(vm.planRows[0]).toMatchObject({ materialId: 1988, demandQuantity: 0.5 })
    expect(vm.planRows[0].procurement).toMatchObject({
      mode: 'group',
      status: SchemeStatus.READY.value,
      coveredQuantity: 0.5,
      remainingQuantity: 0,
    })
    expect(vm.planRows[0].procurement.items).toHaveLength(1)
    expect(vm.planRows[0].procurement.items[0].materialId).toBe(1989)
    expect(vm.planRows[0].procurement.items.some((item: any) => item.materialId === 1988)).toBe(
      false
    )

    await vm.openEdit(vm.planRows[0])
    await flushPromises()
    await vm.onPurchaseModeChange('self')
    await flushPromises()
    expect(vm.purchaseMode).toBe('self')
    expect(vm.draft.materialId).toBe(1988)
    expect(vm.draftGroupItems).toHaveLength(0)
    expect(mocks.preview).toHaveBeenLastCalledWith(
      expect.objectContaining({
        purchaseMode: 'self',
        sourceMaterialId: 1988,
        item: expect.objectContaining({ materialId: 1988 }),
      })
    )
    await vm.confirmAddMaterial()
    expect(vm.planRows[0].procurement.mode).toBe('self')
    expect(vm.planRows[0].procurement.items).toHaveLength(1)
    expect(vm.planRows[0].procurement.items[0].materialId).toBe(1988)
    expect(vm.planRows[0].procurement.items.some((item: any) => item.materialId === 1989)).toBe(
      false
    )
  })
  it('BOM组按供应商下单，全部叶物料完成后只关联一次来源预警', async () => {
    const relation = {
      status: 'OK',
      sourceMaterialId: 1988,
      sourceMaterialCode: 'RM000001',
      sourceMaterialName: 'PET200',
      sourceMaterialSpec: '200*80mm',
      sourceUnit: 'PCS',
      sourceQuantity: 0.5,
      bomId: 4,
      bomCode: 'RM000001-MFG',
      bomVersion: 'V1.0',
      bomApproveStatus: 3,
      bomApproveStatusLabel: '已批准',
      leaves: [
        {
          materialId: 1989,
          materialCode: 'RM000002',
          materialName: 'PET200',
          specification: '200mm',
          unit: '㎡',
          quantity: 0.008,
          unitQuantity: 0.016,
          conversionText: '1 PCS = 0.016 ㎡',
          supplierId: 16,
          supplierName: '供应商甲',
          bomChainText: 'RM000001-MFG V1.0',
        },
        {
          materialId: 1990,
          materialCode: 'RM000003',
          materialName: 'PET200',
          specification: '200mm',
          unit: 'PCS',
          quantity: 1,
          unitQuantity: 2,
          conversionText: '1 PCS = 2 PCS',
          supplierId: 17,
          supplierName: '供应商乙',
          bomChainText: 'RM000001-MFG V1.0',
        },
      ],
    }
    mocks.suggestions.mockResolvedValue({
      data: [
        {
          materialId: 1988,
          materialCode: 'RM000001',
          materialName: 'PET200',
          materialSpec: '200*80mm',
          unit: 'PCS',
          suggestQuantity: 0.5,
          sourceAlertId: 7,
          reason: '样品单[SP7]缺料，建议补货',
          materialRelation: relation,
        },
      ],
    })
    const sourceMaterial = {
      ...material,
      materialId: 1988,
      materialCode: 'RM000001',
      materialName: 'PET200',
      materialSpec: '200*80mm',
      unit: 'PCS',
    }
    mocks.material.mockImplementation(async (id: number) => ({
      data:
        id === 1988
          ? sourceMaterial
          : id === 1989
            ? { ...material, materialId: 1989, materialCode: 'RM000002', unit: '㎡' }
            : { ...material, materialId: 1990, materialCode: 'RM000003', unit: 'PCS' },
    }))
    mocks.preview.mockImplementation(async (request: any) => {
      if (request.purchaseMode === 'group') {
        const items = (request.groupItems || []).map((groupItem: any) => ({
          supplierId: groupItem.supplierId,
          supplierName: groupItem.item.supplierName || '供应商',
          item: { ...groupItem.item, quantity: groupItem.item.purchaseQuantity },
          status: SchemeStatus.READY.value,
          message: 'BOM 组',
        }))
        return {
          data: {
            item: items[0]?.item,
            supplierName: items[0]?.supplierName,
            status: SchemeStatus.READY.value,
            coveredQuantity: 0.5,
            remainingQuantity: 0,
            message: '按母规格（BOM 组，2 个叶物料）',
            materialRelation: relation,
            items,
          },
        }
      }
      return { data: { item: request.item, status: SchemeStatus.NEEDS_CONFIRMATION.value } }
    })
    const { vm } = mount()
    await flushPromises()
    vm.handleSelectionChange(vm.planRows)
    await vm.handleConfirmPlan()
    expect(vm.confirmGroups).toHaveLength(2)
    expect(vm.confirmGroups.map((group: any) => group.supplierId)).toEqual([16, 17])
    expect(vm.confirmGroups[0].items).toHaveLength(1)
    expect(vm.confirmGroups[1].items).toHaveLength(1)

    await vm.startGroup(vm.confirmGroups[0])
    expect(vm.orderSeed.items).toHaveLength(1)
    expect(vm.orderSeed.items[0].materialId).toBe(1989)
    await vm.handleOrderSaved({ orderNo: 'PO-A', items: vm.orderSeed.items.map((i: any) => ({ ...i })) })
    expect(vm.planRows).toHaveLength(1)
    expect(mocks.batch).not.toHaveBeenCalled()

    await vm.startGroup(vm.confirmGroups[1])
    expect(vm.orderSeed.items).toHaveLength(1)
    expect(vm.orderSeed.items[0].materialId).toBe(1990)
    await vm.handleOrderSaved({ orderNo: 'PO-B', items: vm.orderSeed.items.map((i: any) => ({ ...i })) })
    expect(vm.planRows).toHaveLength(0)
    expect(mocks.batch).toHaveBeenCalledTimes(1)
    expect(mocks.batch).toHaveBeenCalledWith(
      expect.objectContaining({ alertIds: [7], materialIds: [1988], relatedOrderNo: 'PO-B' })
    )
  })
  it('缺BOM关系显示缺BOM且不能选择母规格', async () => {
    mocks.suggestions.mockResolvedValue({
      data: [
        {
          ...material,
          materialId: 1988,
          materialCode: 'RM000001',
          unit: 'PCS',
          suggestQuantity: 1,
          sourceAlertId: 7,
          materialRelation: {
            status: 'MISSING_BOM',
            sourceMaterialId: 1988,
            sourceMaterialCode: 'RM000001',
            sourceMaterialName: 'PET200',
            sourceUnit: 'PCS',
            message: '缺 BOM：未配置下层制造 BOM',
          },
        },
      ],
    })
    mocks.material.mockResolvedValue({
      data: { ...material, materialId: 1988, materialCode: 'RM000001', unit: 'PCS' },
    })
    const { vm } = mount()
    await flushPromises()
    expect(vm.relationText(vm.planRows[0].materialRelation)).toContain('缺 BOM')
    await vm.openEdit(vm.planRows[0])
    expect(vm.canPurchaseParent).toBe(false)
    expect(vm.parentMaterialLabel).toContain('缺 BOM')
    expect(vm.materialRelationHint).toContain('缺 BOM')
  })
  it('导出区分库存基本数量与计价数量，不混合汇总为件', async () => {
    const { vm } = mount()
    await flushPromises()
    await addRoll(vm)
    expect(vm.exportRows()[0]).toMatchObject({
      计划采购量: 2,
      采购单位: '卷',
      基本单位: '㎡',
      库存基本数量: 19.5,
      计价数量: '19.5 ㎡',
      原始需求: '',
    })
  })
})
