import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount, shallowMount } from '@vue/test-utils'
import { nextTick } from 'vue'
import ElementPlus from 'element-plus'
import Page from '../index.vue'
import {
  InkDemandNatureEnum as Nature,
  InkDemandSourceEnum as Source,
  InkDemandStatusEnum as Status,
} from '@/enums/product/inkDemand'
import { InkLedgerTypeEnum as Flow } from '@/enums/product/inkLedger'
const mocks = vi.hoisted(() => ({
  route: { query: {} as Record<string, string> },
  router: { push: vi.fn() },
  orderDemands: vi.fn(),
  createForOrder: vi.fn(),
  info: vi.fn(),
  list: vi.fn(),
  detail: vi.fn(),
  create: vi.fn(),
  gaps: vi.fn(),
  reservations: vi.fn(),
  batches: vi.fn(),
  reserve: vi.fn(),
  allocate: vi.fn(),
  close: vi.fn(),
  orderColors: vi.fn(),
  openLines: vi.fn(),
  mixPlan: vi.fn(),
  flows: vi.fn(),
  warning: vi.fn(),
  error: vi.fn(),
  success: vi.fn(),
  prompt: vi.fn(),
}))
const permission = vi.hoisted(() => ({ inkEdit: true }))
vi.mock('@/directives', () => ({
  hasPermi: (values: string[] | string) => {
    const list = Array.isArray(values) ? values : [values]
    return list.includes('ink:edit') ? permission.inkEdit : true
  },
}))
vi.mock('@/api/engineering/inkDemand', () => ({ inkDemandApi: mocks }))
vi.mock('@/api/engineering/inkLedger', () => ({ inkLedgerApi: { list: mocks.flows } }))
vi.mock('vue-router', async (original) => ({
  ...(await original<typeof import('vue-router')>()),
  useRoute: () => mocks.route,
  useRouter: () => mocks.router,
}))
vi.mock('element-plus', async (original) => ({
  ...(await original<typeof import('element-plus')>()),
  ElMessage: mocks,
  ElMessageBox: { prompt: mocks.prompt },
}))
const wrappers: ReturnType<typeof shallowMount>[] = []
const mountedWrappers: ReturnType<typeof mount>[] = []
const state = (w: ReturnType<typeof shallowMount>) => (w.vm as any).$.setupState
function render() {
  const w = shallowMount(Page, {
    global: {
      renderStubDefaultSlot: true,
      directives: { loading: () => {}, hasPermi: () => {} },
      stubs: {
        ElTableColumn: { name: 'ElTableColumn', props: ['label', 'prop'], template: '<span />' },
        AppDialog: { template: '<section><slot/><slot name="footer"/></section>' },
      },
    },
  })
  wrappers.push(w)
  return w
}
/** 真实 ElementPlus 表格挂载：用于验证列表展开后的覆盖列、状态标签与行操作可见性。 */
function renderFull() {
  const w = mount(Page, {
    global: {
      plugins: [ElementPlus],
      directives: {
        loading: () => {},
        hasPermi: {
          mounted(el: HTMLElement, binding: any) {
            const values = Array.isArray(binding.value) ? binding.value : [binding.value]
            if (!permission.inkEdit && values.includes('ink:edit')) el.parentNode?.removeChild(el)
          },
        },
      },
      stubs: {
        AppDialog: {
          props: ['modelValue'],
          template: '<section v-if="modelValue" data-dialog><slot/><slot name="footer"/></section>',
        },
        DemandLinePicker: true,
        ProductionOrderSelector: true,
        ColorCodePicker: true,
        EnumSelect: true,
      },
    },
  })
  mountedWrappers.push(w)
  return w
}
const line = {
  lineId: 3,
  colorNo: 'C1',
  demandGrams: 10,
  fulfilledGrams: 2,
  remainingGrams: 8,
  reservedGrams: 1,
  availableGrams: 3,
  gapGrams: 5,
  effectivePlannedGrams: 4,
  effectivePostedGrams: 2,
  effectiveReservedGrams: 1,
  effectiveCoveredGrams: 7,
  uncoveredGrams: 3,
  coverageStatus: 'PARTIAL',
}
const demand = {
  demandId: 1,
  demandNo: 'ID-1',
  sourceType: Source.PRODUCTION_ORDER.value,
  sourceId: 11,
  sourceNo: 'WO11',
  nature: Nature.CONSUME.value,
  status: Status.PARTIAL.value,
  lines: [line],
}
const batch = {
  batchId: 5,
  batchNo: 'INK-5',
  tankNo: 'T1',
  colorNo: 'C1',
  status: 'AVAILABLE',
  balanceGrams: 3,
  reservedGrams: 1,
  freeGrams: 2,
  reservations: [{ reservationId: 1, demandNo: 'OTHER', grams: 1 }],
}
beforeEach(() => {
  vi.resetAllMocks()
  permission.inkEdit = true
  mocks.route.query = {}
  mocks.orderDemands.mockResolvedValue({ data: [] })
  mocks.createForOrder.mockResolvedValue({ data: { reused: false, demand } })
  mocks.list.mockResolvedValue({ data: { records: [demand], total: 1 } })
  mocks.detail.mockResolvedValue({ data: demand })
  mocks.gaps.mockResolvedValue({
    data: [{ colorNo: 'C1', needGrams: 8, availableGrams: 3, gapGrams: 5 }],
  })
  mocks.reservations.mockResolvedValue({ data: [{ demandNo: 'OTHER', batchId: 5, grams: 1 }] })
  mocks.orderColors.mockResolvedValue({ data: ['C1', 'C2'] })
  mocks.batches.mockResolvedValue({ data: [batch] })
  mocks.flows.mockResolvedValue({
    data: {
      records: [
        { ledgerId: 7, transactionType: Flow.OUT.value, batchId: 5, grams: 2 },
        { ledgerId: 8, transactionType: Flow.IN.value, batchId: 5, grams: 10 },
      ],
      total: 2,
    },
  })
  mocks.create.mockResolvedValue({ data: demand })
  mocks.openLines.mockResolvedValue({ data: [] })
  mocks.mixPlan.mockResolvedValue({ data: { colorNo: 'C1', suggestedGrams: 0, lines: [] } })
  mocks.reserve.mockResolvedValue({})
  mocks.allocate.mockResolvedValue({})
  mocks.close.mockResolvedValue({})
  mocks.prompt.mockResolvedValue({ value: '取消生产' })
})
afterEach(() => {
  wrappers.splice(0).forEach((w) => w.unmount())
  mountedWrappers.splice(0).forEach((w) => w.unmount())
})
describe('油墨需求', () => {
  it('工单入口只读服务器冻结色号，锁定来源且未读完或换单后不能保存', async () => {
    mocks.route.query = { create: '1', orderId: '11' }
    const w = render()
    await flushPromises()
    const s = state(w)
    expect(s.creating).toBe(true)
    expect(mocks.orderDemands).toHaveBeenCalledWith(11)
    expect(s.workOrderEntryOrderId).toBe(11)
    expect(mocks.orderColors).toHaveBeenCalledWith(11)
    expect(s.form.sourceType).toBe(Source.PRODUCTION_ORDER.value)
    expect(s.form.nature).toBe(Nature.CONSUME.value)
    expect(s.form.lines.map((row: any) => row.colorNo)).toEqual(['C1', 'C2'])
    expect(w.findAllComponents({ name: 'ColorCodePicker' })).toHaveLength(0)
    s.form.lines.forEach((row: any) => {
      row.grams = 2
    })
    await s.create()
    expect(mocks.createForOrder).toHaveBeenCalledWith(
      11,
      expect.objectContaining({
        sourceType: Source.PRODUCTION_ORDER.value,
        sourceId: 11,
        lines: [
          { colorNo: 'C1', grams: 2 },
          { colorNo: 'C2', grams: 2 },
        ],
      })
    )
    expect(mocks.create).not.toHaveBeenCalled()
    s.form.sourceId = 12
    s.invalidateColors()
    await s.create()
    expect(mocks.createForOrder).toHaveBeenCalledTimes(1)
  })
  it('正常手工新建生产工单需求仍走普通创建接口', async () => {
    const w = render()
    const s = state(w)
    s.openCreate()
    s.form.sourceType = Source.PRODUCTION_ORDER.value
    s.form.sourceId = 11
    await s.loadColors()
    s.form.lines.forEach((row: any) => {
      row.grams = 3
    })
    await s.create()
    expect(s.workOrderEntryOrderId).toBeUndefined()
    expect(mocks.create).toHaveBeenCalledWith(
      expect.objectContaining({ sourceType: Source.PRODUCTION_ORDER.value, sourceId: 11 })
    )
    expect(mocks.createForOrder).not.toHaveBeenCalled()
  })
  it('选择生产工单后自动读取冻结色号，清空时清掉已读色号', async () => {
    const w = render()
    const s = state(w)
    s.openCreate()
    s.form.sourceType = Source.PRODUCTION_ORDER.value
    s.onOrderSelected({ orderId: '11', orderNo: 'WO11' })
    await flushPromises()
    expect(mocks.orderColors).toHaveBeenCalledWith(11)
    expect(s.form.sourceId).toBe(11)
    expect(s.form.lines.map((row: any) => row.colorNo)).toEqual(['C1', 'C2'])
    expect(s.loadedOrderId).toBe(11)
    s.onOrderSelected(null)
    expect(s.form.lines).toEqual([])
    expect(s.loadedOrderId).toBeUndefined()
  })
  it('旧工单请求晚到不能覆盖新工单色号', async () => {
    let resolve!: (v: any) => void
    mocks.orderColors.mockReturnValueOnce(
      new Promise((done) => {
        resolve = done
      })
    )
    const w = render()
    const s = state(w)
    s.openCreate()
    s.form.sourceType = Source.PRODUCTION_ORDER.value
    s.form.sourceId = 11
    const old = s.loadColors()
    s.form.sourceId = 12
    s.invalidateColors()
    await s.loadColors()
    resolve({ data: ['OLD'] })
    await old
    expect(s.loadedOrderId).toBe(12)
    expect(s.form.lines.map((row: any) => row.colorNo)).toEqual(['C1', 'C2'])
  })
  it('手工或打样使用档案色号，失败重试沿用请求标识', async () => {
    const w = render()
    const s = state(w)
    s.openCreate()
    s.form.sourceType = Source.ENGINEERING_SAMPLE.value
    s.sourceChanged()
    s.form.sourceNo = 'SAMPLE1'
    s.form.lines = [{ colorNo: 'C1', grams: 10 }]
    mocks.create.mockRejectedValueOnce(new Error('网络中断'))
    const request = s.form.requestId
    await s.create()
    expect(s.creating).toBe(true)
    await s.create()
    expect(mocks.create.mock.calls.map((call) => call[0].requestId)).toEqual([request, request])
  })
  it('缺口与可用量采用服务端结果，并显示他人的预占', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    expect(s.gaps).toEqual([{ colorNo: 'C1', needGrams: 8, availableGrams: 3, gapGrams: 5 }])
    expect(s.reservations[0].demandNo).toBe('OTHER')
    await s.show(demand)
    expect(s.detail.status).toBe(Status.PARTIAL.value)
    await s.openOperation(line, 'reserve')
    expect(s.batches[0].reservations[0].demandNo).toBe('OTHER')
    await s.chooseBatch(batch)
    s.operationGrams = 1
    await s.submitOperation()
    expect(mocks.reserve).toHaveBeenCalledWith(3, expect.objectContaining({ batchId: 5, grams: 1 }))
    expect(mocks.allocate).not.toHaveBeenCalled()
  })
  it('消耗只关联真实OUT，不重复出库；备货只关联入库罐', async () => {
    const w = render()
    const s = state(w)
    await s.show(demand)
    await s.openOperation(line, 'consume')
    await s.chooseBatch(batch)
    expect(s.flows.map((row: any) => row.ledgerId)).toEqual([7])
    s.selectedLedger = 7
    s.operationGrams = 2
    await s.submitOperation()
    expect(mocks.allocate).toHaveBeenCalledWith(
      3,
      expect.objectContaining({ batchId: 5, ledgerId: 7, grams: 2 })
    )
    await s.openOperation(line, 'receive')
    await s.chooseBatch(batch)
    s.operationGrams = 3
    await s.submitOperation()
    expect(mocks.allocate).toHaveBeenLastCalledWith(
      3,
      expect.objectContaining({ batchId: 5, ledgerId: undefined, grams: 3 })
    )
    expect(mocks.reserve).not.toHaveBeenCalled()
  })
  it('备货详情没有已满足、缺口及预占列；关闭携带原因', async () => {
    mocks.detail.mockResolvedValue({
      data: {
        ...demand,
        nature: Nature.REPLENISH.value,
        status: Status.COMPLETED.value,
        lines: [{ ...line, receivedGrams: 10, remainingGrams: 0 }],
      },
    })
    const w = render()
    const s = state(w)
    await s.show(demand)
    const labels = w.findAllComponents({ name: 'ElTableColumn' }).map((c) => c.props('label'))
    expect(labels).toContain('关联入库(g)')
    expect(labels).not.toContain('已领用(g)')
    expect(labels).not.toContain('可用(g)')
    await s.close(demand)
    expect(mocks.close).toHaveBeenCalledWith(1, '取消生产')
  })
  it('合并调墨统一走共用选择器，只带同色号结果跳转调配', async () => {
    const w = render()
    const s = state(w)
    await flushPromises()
    expect(w.findComponent({ name: 'DemandLinePicker' }).exists()).toBe(true)
    s.openMix()
    expect(s.mixVisible).toBe(true)
    await s.startMix({
      colorNo: 'C1',
      lineIds: [3, 4],
      suggestedGrams: 14,
      lines: [],
    })
    // 候选与同色号约束由共用组件负责，页面不再维护第二套勾选逻辑
    expect(mocks.openLines).not.toHaveBeenCalled()
    expect(mocks.mixPlan).not.toHaveBeenCalled()
    expect(mocks.router.push).toHaveBeenCalledWith({
      path: '/ink/ink-batch',
      query: {
        create: '1',
        colorNo: 'C1',
        suggestedGrams: '14',
        mixRequestId: expect.any(String),
        demandLineIds: '3,4',
      },
    })
  })
  it('详情展示需求行分配/履行明细', async () => {
    mocks.detail.mockResolvedValue({
      data: {
        ...demand,
        lines: [
          {
            ...line,
            allocations: [
              {
                allocationId: 1,
                lineId: 3,
                batchId: 5,
                batchNo: 'INK-5',
                tankNo: 'T1',
                grams: 2,
                status: 'PLANNED',
              },
            ],
          },
        ],
      },
    })
    const w = render()
    const s = state(w)
    await s.show(demand)
    await flushPromises()
    expect(s.detail.lines[0].allocations[0].batchNo).toBe('INK-5')
    expect(s.detail.lines[0].allocations[0].status).toBe('PLANNED')
  })
  it('详情展示有效覆盖来源、剩余未覆盖与独立覆盖状态，需求状态仍保持服务端值', async () => {
    const w = render()
    const s = state(w)
    await s.show(demand)
    await flushPromises()
    const labels = w.findAllComponents({ name: 'ElTableColumn' }).map((c) => c.props('label'))
    expect(labels).toEqual(
      expect.arrayContaining([
        '调配计划(g)',
        '库存预占(g)',
        '实际领用(g)',
        '有效覆盖(g)',
        '剩余未覆盖(g)',
        '覆盖状态',
        '账本可用(g)',
        '账本缺口(g)',
      ])
    )
    expect(s.detail.status).toBe(Status.PARTIAL.value)
    expect(s.detail.lines[0].coverageStatus).toBe('PARTIAL')
    expect(s.detail.lines[0].effectiveCoveredGrams).toBe(7)
    expect(s.detail.lines[0].uncoveredGrams).toBe(3)
    expect(s.detail.lines[0].effectivePlannedGrams).toBe(4)
  })
  it('合并调墨行操作带出色号锁定，不自动创建调配或需求', async () => {
    const w = render()
    const s = state(w)
    s.openMix('C1')
    expect(s.mixColorNo).toBe('C1')
    expect(s.mixVisible).toBe(true)
    expect(mocks.create).not.toHaveBeenCalled()
    expect(mocks.reserve).not.toHaveBeenCalled()
    expect(mocks.allocate).not.toHaveBeenCalled()
    s.openMix()
    expect(s.mixColorNo).toBe('')
  })
})

describe('油墨需求覆盖与处理入口交互', () => {
  async function expandFirst(w: ReturnType<typeof mount>) {
    await flushPromises()
    const tableVm = w.findAllComponents({ name: 'ElTable' })[0].vm as any
    tableVm.toggleRowExpansion(demand, true)
    await nextTick()
    await flushPromises()
  }
  it('列表展开显示有效覆盖列、覆盖状态与三种处理入口', async () => {
    permission.inkEdit = true
    const w = renderFull()
    await expandFirst(w)
    const expanded = w.text()
    expect(expanded).toContain('调配计划(g)')
    expect(expanded).toContain('库存预占(g)')
    expect(expanded).toContain('实际领用(g)')
    expect(expanded).toContain('有效覆盖(g)')
    expect(expanded).toContain('剩余未覆盖(g)')
    expect(expanded).toContain('部分覆盖')
    const buttons = w.findAll('button').map((b) => b.text().trim())
    expect(buttons).toContain('库存分配（预占现有罐）')
    expect(buttons).toContain('合并调墨')
    expect(buttons).toContain('关联领用流水')
  })
  it('无 ink:edit 权限隐藏行处理入口，覆盖信息仍可只读查看', async () => {
    permission.inkEdit = false
    const w = renderFull()
    await expandFirst(w)
    const text = w.text()
    expect(text).toContain('部分覆盖')
    expect(text).toContain('剩余未覆盖(g)')
    const buttons = w.findAll('button').map((b) => b.text().trim())
    expect(buttons).not.toContain('库存分配（预占现有罐）')
    expect(buttons).not.toContain('合并调墨')
    expect(buttons).not.toContain('关联领用流水')
  })
  it('已关闭需求不显示行处理入口；备货行只显示关联入库罐', async () => {
    permission.inkEdit = true
    const closedDemand = {
      ...demand,
      demandId: 1,
      demandNo: 'ID-1',
      status: Status.CLOSED.value,
    }
    const replenishDemand = {
      ...demand,
      demandId: 2,
      demandNo: 'ID-2',
      nature: Nature.REPLENISH.value,
      status: Status.OPEN.value,
      lines: [{ ...line, lineId: 4, receivedGrams: 4, remainingGrams: 6 }],
    }
    mocks.list.mockResolvedValue({
      data: { records: [closedDemand, replenishDemand], total: 2 },
    })
    const w = renderFull()
    await flushPromises()
    const tableVm = w.findAllComponents({ name: 'ElTable' })[0].vm as any
    tableVm.toggleRowExpansion(closedDemand, true)
    tableVm.toggleRowExpansion(replenishDemand, true)
    await nextTick()
    await flushPromises()
    const text = w.text()
    expect(text).toContain('关联入库(g)')
    const buttons = w.findAll('button').map((b) => b.text().trim())
    expect(buttons).toContain('关联入库罐')
    expect(buttons).not.toContain('库存分配（预占现有罐）')
    expect(buttons).not.toContain('关联领用流水')
  })
})

describe('工单油墨需求入口', () => {
  it('已有未关闭需求直接展示原单，不再次创建', async () => {
    mocks.route.query = { create: '1', orderId: '11' }
    mocks.orderDemands.mockResolvedValue({ data: [demand] })
    const w = render()
    await flushPromises()
    const s = state(w)
    expect(mocks.orderDemands).toHaveBeenCalledWith(11)
    expect(s.creating).toBe(false)
    expect(s.workOrderEntryOrderId).toBeUndefined()
    expect(mocks.detail).toHaveBeenCalledWith(1)
    expect(mocks.orderColors).not.toHaveBeenCalled()
    expect(mocks.createForOrder).not.toHaveBeenCalled()
    expect(mocks.create).not.toHaveBeenCalled()
  })
  it('无需求时带齐冻结色号并锁定当前工单，未填克数不保存；确认后走服务端防重入口', async () => {
    mocks.route.query = { create: '1', orderId: '11' }
    const w = render()
    await flushPromises()
    const s = state(w)
    expect(s.form.sourceId).toBe(11)
    expect(s.form.sourceType).toBe(Source.PRODUCTION_ORDER.value)
    expect(s.form.nature).toBe(Nature.CONSUME.value)
    expect(s.workOrderEntryOrderId).toBe(11)
    expect(s.form.lines.map((row: any) => row.colorNo)).toEqual(['C1', 'C2'])
    await s.create()
    expect(mocks.createForOrder).not.toHaveBeenCalled()
    s.form.lines.forEach((row: any) => {
      row.grams = 10
    })
    await s.create()
    expect(mocks.createForOrder).toHaveBeenCalledWith(
      11,
      expect.objectContaining({
        sourceId: 11,
        nature: Nature.CONSUME.value,
        lines: [
          { colorNo: 'C1', grams: 10 },
          { colorNo: 'C2', grams: 10 },
        ],
      })
    )
    expect(mocks.create).not.toHaveBeenCalled()
  })
  it('重复需求检查失败不静默打开新建表单', async () => {
    mocks.route.query = { create: '1', orderId: '11' }
    mocks.orderDemands.mockRejectedValue(new Error('检查失败'))
    const w = render()
    await flushPromises()
    expect(state(w).creating).toBe(false)
    expect(mocks.orderColors).not.toHaveBeenCalled()
    expect(mocks.error).toHaveBeenCalled()
  })
  it('无 ink:edit 权限时工单入口不查需求也不打开新建表单', async () => {
    permission.inkEdit = false
    mocks.route.query = { create: '1', orderId: '11' }
    const w = render()
    await flushPromises()
    const s = state(w)
    expect(s.creating).toBe(false)
    expect(mocks.orderDemands).not.toHaveBeenCalled()
    expect(mocks.orderColors).not.toHaveBeenCalled()
    expect(mocks.warning).toHaveBeenCalledWith('没有创建油墨需求权限')
    expect(mocks.createForOrder).not.toHaveBeenCalled()
    expect(mocks.create).not.toHaveBeenCalled()
  })
  it('工单入口自动打开与取消都不创建需求', async () => {
    mocks.route.query = { create: '1', orderId: '11' }
    const w = render()
    await flushPromises()
    const s = state(w)
    expect(s.creating).toBe(true)
    expect(mocks.createForOrder).not.toHaveBeenCalled()
    s.form.lines.forEach((row: any) => {
      row.grams = 10
    })
    s.creating = false
    await flushPromises()
    expect(mocks.createForOrder).not.toHaveBeenCalled()
    expect(mocks.create).not.toHaveBeenCalled()
  })
})
