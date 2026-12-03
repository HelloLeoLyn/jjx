import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, shallowMount } from '@vue/test-utils'
import Page from '../index.vue'
import ExecutionDialog from '../RequirementExecutionDialog.vue'
import {
  RequirementStatusEnum,
  RequirementDocumentTypeEnum,
} from '@/enums/production/requirementPlan'

const api = vi.hoisted(() => ({
  preview: vi.fn(),
  confirm: vi.fn(),
  list: vi.fn(),
  get: vi.fn(),
  cancel: vi.fn(),
  revalidate: vi.fn(),
  execute: vi.fn(),
  hasPermission: vi.fn(),
  message: { error: vi.fn(), success: vi.fn(), warning: vi.fn(), info: vi.fn() },
  prompt: vi.fn(),
}))
vi.mock('@/api/production/requirementPlan', () => ({
  previewRequirement: api.preview,
  confirmRequirement: api.confirm,
  listRequirements: api.list,
  getRequirement: api.get,
  cancelRequirement: api.cancel,
  revalidateRequirement: api.revalidate,
  executeRequirement: api.execute,
}))
vi.mock('@/api/product', () => ({ searchProduct: vi.fn() }))
vi.mock('@/api/inventory/warehouse', () => ({
  warehouseApi: { list: vi.fn().mockResolvedValue({ data: { records: [] } }) },
}))
vi.mock('@/api/product/routing', () => ({ productRouteApi: { listProductRoute: vi.fn() } }))
vi.mock('@/components/Selector/SupplierSelector.vue', () => ({ default: { template: '<div />' } }))
vi.mock('@/store/modules/user', () => ({
  useUserStore: () => ({ hasPermission: api.hasPermission }),
}))
vi.mock('element-plus', async (original) => ({
  ...(await original<typeof import('element-plus')>()),
  ElMessage: api.message,
  ElMessageBox: { prompt: api.prompt },
}))
const wrappers: ReturnType<typeof shallowMount>[] = []
const summary = () => ({
  confirmSupported: true,
  previewToken: 'a'.repeat(64),
  productId: 1,
  productCode: 'FG',
  productName: '成品A',
  productUnit: 'PCS',
  requestedQuantity: 100,
  demandDate: '2026-12-10',
  productRequirement: {
    demandQuantity: 100,
    stockOnHand: 20,
    stockReserved: 0,
    safeStock: 0,
    safeStockDeducted: false,
    availableForDemand: 20,
    allocatedStock: 20,
    productionQtyExact: '80/1',
    productionQtyApprox: 80,
  },
  nodes: [
    { nodeId: 1, outputCode: 'FG', outputName: '成品A', outputUnit: 'PCS', expandQtyApprox: 80 },
  ],
  lines: [
    {
      materialId: 100,
      materialCode: 'RM',
      materialName: '原料',
      stockUnit: 'G',
      lossAppliedQtyApprox: 90,
      makeGapQtyApprox: 0,
      purchaseGapQtyApprox: 10,
      gapQtyApprox: 10,
    },
  ],
})
const detail = () => ({
  request: {
    id: 7,
    requestNo: 'MR007',
    status: RequirementStatusEnum.CONFIRMED.value,
    demandDate: '2026-12-10',
  },
  summary: summary(),
  allocations: [],
  executions: [],
})
const stubs = {
  ElCard: { template: '<div><slot name="header"/><slot/></div>' },
  ElForm: { template: '<form><slot/></form>' },
  ElFormItem: { template: '<div><slot/></div>' },
  ElButton: {
    props: ['disabled', 'loading'],
    emits: ['click'],
    template: '<button :disabled="disabled || loading" @click="$emit(\'click\')"><slot/></button>',
  },
  ElTable: { props: ['data'], template: '<div class="table" />' },
  ElDialog: { props: ['modelValue'], template: '<div><slot/><slot name="footer"/></div>' },
}
function render(component: any = Page, props: any = {}) {
  const wrapper = shallowMount(component, {
    props,
    global: { stubs, directives: { loading: () => {} }, renderStubDefaultSlot: true },
  })
  wrappers.push(wrapper)
  return wrapper
}
const state = (w: any): any => w.vm.$.setupState
const button = (w: any, name: string) => w.findAll('button').find((b: any) => b.text() === name)
function deferred() {
  let resolve!: (value: any) => void
  const promise = new Promise((r) => {
    resolve = r
  })
  return { resolve, promise }
}
beforeEach(() => {
  vi.clearAllMocks()
  api.hasPermission.mockReturnValue(true)
  api.preview.mockResolvedValue({ data: summary() })
  api.list.mockResolvedValue({ data: [] })
  api.confirm.mockResolvedValue({ data: detail() })
  api.get.mockResolvedValue({ data: detail() })
  api.prompt.mockResolvedValue({ value: '业务取消' })
  api.execute.mockResolvedValue({ data: { documentId: 9 } })
  vi.stubGlobal('crypto', { getRandomValues: (bytes: Uint8Array) => bytes.fill(1) })
})
afterEach(() => {
  wrappers.splice(0).forEach((w) => w.unmount())
  vi.unstubAllGlobals()
})

describe('需求计划页面', () => {
  it('成品需求100/生产80分列，确认仍提交原始需求100', async () => {
    const w = render()
    const s = state(w)
    s.form.productId = 1
    await s.runPreview()
    await flushPromises()
    const rows = w.findComponent(stubs.ElTable).props('data') as any[]
    expect(rows[0]).toMatchObject({ kind: '成品', demand: 100, productionQty: 80 })
    await button(w, '确认需求并分配供给')!.trigger('click')
    await flushPromises()
    expect(api.confirm).toHaveBeenCalledWith(
      expect.objectContaining({
        quantity: 100,
        previewToken: 'a'.repeat(64),
        demandDate: '2026-12-10',
      })
    )
    expect(w.text()).toContain('MR007')
    expect(button(w, '确认需求并分配供给')).toBeUndefined()
  })
  it('修改条件后旧试算响应不能回填或供确认', async () => {
    const pending = deferred()
    api.preview.mockReturnValueOnce(pending.promise)
    const w = render()
    const s = state(w)
    s.form.productId = 1
    const loading = s.runPreview()
    s.form.quantity = 200
    pending.resolve({ data: summary() })
    await loading
    await flushPromises()
    expect(s.summary).toBeNull()
    expect(button(w, '确认需求并分配供给')).toBeUndefined()
  })
  it('确认网络失败后保留同一幂等键重试', async () => {
    api.confirm.mockRejectedValueOnce(new Error('network'))
    const w = render()
    const s = state(w)
    s.form.productId = 1
    await s.runPreview()
    await s.confirmPlan()
    await s.confirmPlan()
    expect(api.confirm.mock.calls[0][0].idempotencyKey).toBe(
      api.confirm.mock.calls[1][0].idempotencyKey
    )
  })
  it('迁移未安装或没有创建权限时不显示确认按钮', async () => {
    api.preview.mockResolvedValue({ data: { ...summary(), confirmSupported: false } })
    const w = render()
    const s = state(w)
    s.form.productId = 1
    await s.runPreview()
    await flushPromises()
    expect(button(w, '确认需求并分配供给')).toBeUndefined()
    api.preview.mockResolvedValue({ data: summary() })
    api.hasPermission.mockReturnValue(false)
    await s.runPreview()
    await flushPromises()
    expect(button(w, '确认需求并分配供给')).toBeUndefined()
  })
  it('回读记录后保留原需求条件，取消调用释放入口', async () => {
    const w = render()
    const s = state(w)
    await s.loadPlan(7)
    expect(s.form.quantity).toBe(100)
    expect(s.form.productId).toBe(1)
    api.cancel.mockResolvedValue({
      data: {
        ...detail(),
        request: { ...detail().request, status: RequirementStatusEnum.CANCELLED.value },
      },
    })
    await s.cancelPlan()
    expect(api.cancel).toHaveBeenCalledWith(7, '业务取消')
    expect(s.confirmation.request.status).toBe(RequirementStatusEnum.CANCELLED.value)
  })
  it('显式核查显示失效结果，保留记录供重新试算', async () => {
    const w = render()
    const s = state(w)
    await s.loadPlan(7)
    api.revalidate.mockResolvedValue({
      data: {
        ...detail(),
        request: { ...detail().request, status: RequirementStatusEnum.INVALIDATED.value },
      },
    })
    await s.revalidatePlan()
    expect(api.revalidate).toHaveBeenCalledWith(7)
    expect(s.confirmation.request.status).toBe(RequirementStatusEnum.INVALIDATED.value)
  })
})
describe('受控开单弹窗', () => {
  it('生产固定按节点80生成草稿，保留动作幂等键', async () => {
    const w = render(ExecutionDialog, { detail: detail() })
    const s = state(w)
    s.open()
    Object.assign(s.form, { orderNo: 'WO001', startDate: '2026-12-03', endDate: '2026-12-10' })
    await s.save()
    expect(api.execute).toHaveBeenCalledWith(
      7,
      'production',
      expect.objectContaining({
        nodeKey: 'NODE:1',
        actionKey: expect.any(String),
        production: expect.objectContaining({ orderNo: 'WO001' }),
      })
    )
    expect(w.emitted('created')).toHaveLength(1)
  })
  it('采购必须明确选择供应商，再提交本行需求', async () => {
    const w = render(ExecutionDialog, { detail: detail() })
    const s = state(w)
    s.open()
    s.selected = 'BUY:100'
    Object.assign(s.form, { startDate: '2026-12-03', endDate: '2026-12-10' })
    await s.save()
    expect(api.execute).not.toHaveBeenCalled()
    s.form.supplierId = 5
    await s.save()
    expect(api.execute).toHaveBeenCalledWith(
      7,
      'purchase',
      expect.objectContaining({
        nodeKey: 'BUY:100',
        purchase: expect.objectContaining({ supplierId: 5 }),
      })
    )
  })
  it('已有执行单据的节点不能再次生成', async () => {
    const data = detail() as any
    data.executions = [
      { nodeKey: 'NODE:1', documentType: RequirementDocumentTypeEnum.PRODUCTION.value },
    ]
    const w = render(ExecutionDialog, { detail: data })
    const s = state(w)
    s.open()
    expect(s.options.find((o: any) => o.key === 'NODE:1').created).toBe(true)
    expect(s.selected).toBe('BUY:100')
  })
})
