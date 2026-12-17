import { describe, expect, it, vi, afterEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { nextTick } from 'vue'
import PendingPlanList from '../PendingPlanList.vue'
import PlanPrecheckDialog from '../PlanPrecheckDialog.vue'

const api = vi.hoisted(() => ({
  getPendingPlanOrders: vi.fn(),
  getPlanPrecheck: vi.fn(),
  generateProductionPlan: vi.fn(),
  retryPlanCheck: vi.fn(),
  retryPlanResources: vi.fn(),
  getPlanResourceDetail: vi.fn(),
}))

vi.mock('@/api/production/planEntry', () => api)

const wrappers: any[] = []
afterEach(() => {
  wrappers.splice(0).forEach((w) => w.unmount())
  document.body.innerHTML = ''
  vi.clearAllMocks()
})

const checkItems = [
  { code: 'CUSTOMER_RECEIPT', label: '客户回签', passed: true, message: '客户回签已确认' },
  { code: 'BOM_ROUTING', label: 'BOM/工艺路线', passed: true, message: 'BOM/工艺路线均有效' },
  { code: 'WORK_SPEC_VERSION', label: '规范版本', passed: true, message: '已锁定最新已发布规范版本' },
  { code: 'NO_ACTIVE_PLAN', label: '无未关闭计划', passed: true, message: '该订单无未关闭生产计划' },
]

function precheck(overrides: Record<string, any> = {}) {
  return {
    orderId: 9,
    orderNo: 'SO9',
    customerName: '客户甲',
    deliveryDate: '2026-12-20',
    totalQuantity: 10,
    blocked: false,
    requiresConfirmation: false,
    hardChecks: checkItems,
    warnings: [
      { code: 'ORDER_KIT', label: '本单齐套', passed: false, message: '本单缺料 1 种物料' },
      { code: 'FINISHED_STOCK', label: '成品可用性', passed: false, message: '成品现货不足' },
      { code: 'MATERIAL_AVAILABILITY', label: '原料可用性', passed: false, message: '原料缺口 1 种' },
    ],
    issues: [],
    semiPreview: { semiRows: [], errors: [] },
    ...overrides,
  }
}

describe('生产计划统一入口', () => {
  it('待排产列表展示已回签订单并提供校验/生成入口', async () => {
    api.getPendingPlanOrders.mockResolvedValue({
      data: {
        records: [
          {
            orderId: 9,
            orderNo: 'SO9',
            customerName: '客户甲',
            deliveryDate: '2026-12-20',
            totalQuantity: 10,
            confirmedAt: '2026-12-15T10:00:00',
          },
        ],
        total: 1,
      },
    })
    const w = mount(PendingPlanList, {
      global: { directives: { hasPermi: () => {} } },
    })
    wrappers.push(w)
    await flushPromises()

    expect(api.getPendingPlanOrders).toHaveBeenCalledWith({ pageNum: 1, pageSize: 20 })
    expect(w.text()).toContain('待排产')
    expect(w.text()).toContain('SO9')
    expect(w.text()).toContain('校验')
    expect(w.text()).toContain('生成生产计划')
  })

  it('硬性校验未通过时生成按钮禁用', async () => {
    api.getPlanPrecheck.mockResolvedValue({
      data: precheck({
        blocked: true,
        hardChecks: [
          { ...checkItems[0], passed: false, message: '客户回签确认后才能生成生产计划' },
          ...checkItems.slice(1),
        ],
      }),
    })
    const w = mount(PlanPrecheckDialog, {
      attachTo: document.body,
      props: { visible: true, orderId: 9 },
      global: { directives: { loading: () => {} } },
    })
    wrappers.push(w)
    await flushPromises()
    await nextTick()

    expect(document.body.textContent).toContain('未通过')
    expect(document.body.textContent).toContain('客户回签确认后才能生成生产计划')
    const button = Array.from(document.body.querySelectorAll('button')).find((b) =>
      b.textContent?.includes('生成生产计划')
    ) as HTMLButtonElement | undefined
    expect(button).toBeTruthy()
    expect(button!.disabled).toBe(true)
    expect(api.generateProductionPlan).not.toHaveBeenCalled()
  })

  it('展示半成品可用性明细与缺口，缺口只提示不阻断', async () => {
    api.getPlanPrecheck.mockResolvedValue({
      data: precheck({
        warnings: [
          { code: 'ORDER_KIT', label: '本单齐套', passed: false, message: '本单缺料 2 种物料' },
          { code: 'FINISHED_STOCK', label: '成品可用性', passed: false, message: '成品现货不足' },
          {
            code: 'SEMI_AVAILABILITY',
            label: '半成品可用性',
            passed: false,
            message: '半成品缺口 1 种：SFG-2（缺口 160PCS）；库存足够部分已抵扣，缺口按制造BOM展开下层原料',
          },
          { code: 'MATERIAL_AVAILABILITY', label: '原料可用性', passed: false, message: '原料缺口 1 种' },
        ],
        semiPreview: {
          semiRows: [
            {
              productCode: 'P-1',
              materialCode: 'SFG-2',
              materialName: '半成品2',
              unit: 'PCS',
              demandQty: 300,
              stockAvailable: 140,
              productionSupply: 50,
              purchaseSupply: 30,
              allocatedStock: 140,
              gapQty: 160,
              makeGapQty: 160,
              purchaseGapQty: 0,
            },
          ],
          errors: [],
        },
      }),
    })
    const w = mount(PlanPrecheckDialog, {
      attachTo: document.body,
      props: { visible: true, orderId: 9 },
      global: { directives: { loading: () => {} } },
    })
    wrappers.push(w)
    await flushPromises()
    await nextTick()

    const content = document.body.textContent || ''
    expect(content).toContain('半成品可用性')
    expect(content).toContain('库存足够部分抵扣')
    expect(content).toContain('SFG-2')
    expect(content).toContain('半成品2')
    expect(content).toContain('300')
    expect(content).toContain('140')
    expect(content).toContain('160')
    expect(content).toContain('50')
    expect(content).toContain('30')
    const button = Array.from(document.body.querySelectorAll('button')).find((b) =>
      b.textContent?.includes('生成生产计划')
    ) as HTMLButtonElement | undefined
    expect(button).toBeTruthy()
    expect(button!.disabled).toBe(false)
  })

  it('缺料只提示不阻断，确认后生成计划', async () => {
    api.getPlanPrecheck.mockResolvedValue({ data: precheck() })
    api.generateProductionPlan.mockResolvedValue({
      data: { orderId: 9, planCount: 1, stockReserveError: '', materialReserveError: '' },
    })
    const w = mount(PlanPrecheckDialog, {
      attachTo: document.body,
      props: { visible: true, orderId: 9 },
      global: { directives: { loading: () => {} } },
    })
    wrappers.push(w)
    await flushPromises()
    await nextTick()

    expect(document.body.textContent).toContain('本单缺料 1 种物料')
    const button = Array.from(document.body.querySelectorAll('button')).find((b) =>
      b.textContent?.includes('生成生产计划')
    ) as HTMLButtonElement | undefined
    expect(button).toBeTruthy()
    expect(button!.disabled).toBe(false)
    button!.click()
    await flushPromises()
    expect(api.generateProductionPlan).toHaveBeenCalledWith(9, false)
    expect(w.emitted('generated')).toHaveLength(1)
  })
})
