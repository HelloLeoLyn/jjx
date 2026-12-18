import { afterEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import SubmitProductionPreview from '../index.vue'

const api = vi.hoisted(() => ({
  getOrder: vi.fn(),
  getPlanPrecheck: vi.fn(),
  generateProductionPlan: vi.fn(),
}))

vi.mock('@/api/sales/order', () => ({
  orderApi: { getOrder: api.getOrder },
}))
vi.mock('@/api/production/planEntry', () => ({
  getPlanPrecheck: api.getPlanPrecheck,
  generateProductionPlan: api.generateProductionPlan,
}))

const wrappers: any[] = []
afterEach(() => {
  wrappers.splice(0).forEach((w) => w.unmount())
  document.body.innerHTML = ''
  vi.clearAllMocks()
})

function makeOrder(overrides: Record<string, any> = {}) {
  return {
    orderId: 9,
    orderNo: 'SO20261218001',
    customerName: '客户甲',
    deliveryDate: '2026-12-20',
    totalQuantity: 10,
    items: [
      {
        id: 1,
        productCode: 'P-001',
        productName: '产品一',
        specification: 'A4',
        quantity: 6,
        unit: 1,
        unitDesc: 'PCS',
      },
      {
        id: 2,
        productCode: 'P-002',
        productName: '产品二',
        specification: 'A5',
        quantity: 4,
        unit: 1,
        unitDesc: 'PCS',
      },
    ],
    ...overrides,
  }
}

function makePrecheck(overrides: Record<string, any> = {}) {
  return {
    orderId: 9,
    orderNo: 'SO20261218001',
    customerName: '客户甲',
    deliveryDate: '2026-12-20',
    totalQuantity: 10,
    blocked: false,
    requiresConfirmation: false,
    hardChecks: [
      { code: 'CUSTOMER_RECEIPT', label: '客户回签', passed: true, message: '客户回签已确认' },
      {
        code: 'WORK_SPEC_VERSION',
        label: '规范版本',
        passed: true,
        message: '已锁定最新已发布规范版本',
      },
    ],
    warnings: [
      { code: 'ORDER_KIT', label: '本单齐套', passed: false, message: '本单缺料 1 种物料' },
      { code: 'FINISHED_STOCK', label: '成品可用性', passed: true, message: '成品现货可满足' },
    ],
    issues: [],
    semiPreview: {
      semiRows: [
        {
          productCode: 'P-001',
          materialCode: 'SFG-001',
          materialName: '半成品一',
          unit: 'PCS',
          projectNames: ['项目A', '项目B'],
          demandQty: 300,
          stockAvailable: 140,
          allocatedQty: 135,
          gapQty: 165,
        },
      ],
      errors: [],
    },
    ...overrides,
  }
}

async function mountPage(orderId = '9') {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      {
        path: '/sales/order/submit-production/:orderId',
        name: 'SubmitProductionPreview',
        component: { template: '<div />' },
      },
      { path: '/sales/order', name: 'SalesOrder', component: { template: '<div />' } },
    ],
  })
  await router.push(`/sales/order/submit-production/${orderId}`)
  await router.isReady()
  const wrapper = mount(SubmitProductionPreview, { global: { plugins: [router] } })
  wrappers.push(wrapper)
  await flushPromises()
  await nextTick()
  return wrapper
}

describe('提交生产独立预览页', () => {
  it('读取真实订单与预检，分区展示订单、规范版本、资源提醒与半成品项目组合', async () => {
    api.getOrder.mockResolvedValue({ data: makeOrder() })
    api.getPlanPrecheck.mockResolvedValue({ data: makePrecheck() })

    const wrapper = await mountPage('9')
    const text = wrapper.text()

    expect(api.getOrder).toHaveBeenCalledWith(9)
    expect(api.getPlanPrecheck).toHaveBeenCalledWith(9)
    expect(api.getOrder).toHaveBeenCalledTimes(1)
    expect(api.getPlanPrecheck).toHaveBeenCalledTimes(1)

    expect(text).toContain('订单摘要')
    expect(text).toContain('档案资料：工程规范')
    expect(text).toContain('规范关联项检查')
    expect(text).toContain('用料提醒')
    expect(text).toContain('用料计算')
    expect(text).toContain('SO20261218001')
    expect(text).toContain('客户甲')
    expect(text).toContain('2026-12-20')
    expect(text).toContain('P-001')
    expect(text).toContain('产品一')
    expect(text).toContain('A4')
    expect(text).toContain('产品二')

    expect(text).toContain('作业规范版本校验状态')
    expect(text).toContain('已定版/已发布')
    expect(text).toContain('已锁定最新已发布规范版本')
    expect(text).toContain('BOM、工艺路线属于工程作业规范版本内容')
    expect(text).toContain('只有作业规范版本未定版/未发布时才阻断提交生产')

    expect(text).toContain('本单齐套')
    expect(text).toContain('本单缺料 1 种物料')
    expect(text).toContain('只做提醒，不阻断提交生产')

    expect(text).toContain('项目A、项目B')
    expect(text).toContain('SFG-001')
    expect(text).toContain('半成品一')
    expect(text).toContain('300')
    expect(text).toContain('140')
    expect(text).toContain('135')
    expect(text).toContain('165')

    expect(text).toContain('提交生产不预占库存，也不固定最终生产数量')
    expect(text).toContain('工单用料计算')
    expect(text).toContain('成品 → 半成品 → 物料')

    const submitButton = wrapper
      .findAll('button')
      .find((button) => button.text().includes('提交生产'))
    expect(submitButton).toBeTruthy()
    expect((submitButton!.element as HTMLButtonElement).disabled).toBe(true)
    expect(api.generateProductionPlan).not.toHaveBeenCalled()
  })

  it('作业规范版本未定版/未发布时展示阻断状态', async () => {
    api.getOrder.mockResolvedValue({ data: makeOrder() })
    api.getPlanPrecheck.mockResolvedValue({
      data: makePrecheck({
        blocked: true,
        hardChecks: [
          {
            code: 'WORK_SPEC_VERSION',
            label: '规范版本',
            passed: false,
            message: '产品P-001作业规范版本未定版/未发布',
          },
        ],
      }),
    })

    const text = (await mountPage('9')).text()

    expect(text).toContain('未定版/未发布（阻断）')
    expect(text).toContain('产品P-001作业规范版本未定版/未发布')
  })

  it('预检缺少 WORK_SPEC_VERSION 时提示未读取', async () => {
    api.getOrder.mockResolvedValue({ data: makeOrder() })
    api.getPlanPrecheck.mockResolvedValue({
      data: makePrecheck({
        hardChecks: [
          { code: 'CUSTOMER_RECEIPT', label: '客户回签', passed: true, message: '客户回签已确认' },
        ],
      }),
    })

    const text = (await mountPage('9')).text()

    expect(text).toContain('WORK_SPEC_VERSION')
    expect(text).toContain('未读取')
    expect(text).toContain('作业规范版本状态未读取')
  })

  it('半成品无数据时说明原因，不虚构行', async () => {
    api.getOrder.mockResolvedValue({ data: makeOrder() })
    api.getPlanPrecheck.mockResolvedValue({
      data: makePrecheck({ semiPreview: { semiRows: [], errors: [] } }),
    })

    const text = (await mountPage('9')).text()

    expect(text).toContain('semiRows 为空')
    expect(text).toContain('页面不虚构数据')
    expect(text).not.toContain('SFG-001')
  })

  it('预检未返回 semiPreview 时提示待接入', async () => {
    api.getOrder.mockResolvedValue({ data: makeOrder() })
    api.getPlanPrecheck.mockResolvedValue({
      data: makePrecheck({ semiPreview: null }),
    })

    const text = (await mountPage('9')).text()

    expect(text).toContain('半成品预览（semiPreview）数据，待接入')
  })

  it('订单读取无权限时显示明确提示，不影响预检区域展示', async () => {
    const denied = Object.assign(new Error('拒绝访问'), { bizCode: 403 })
    api.getOrder.mockRejectedValue(denied)
    api.getPlanPrecheck.mockResolvedValue({ data: makePrecheck() })

    const text = (await mountPage('9')).text()

    expect(text).toContain('订单信息读取失败：无权限访问该订单（权限不足）')
    expect(text).toContain('本单缺料 1 种物料')
  })

  it('预检读取失败时显示明确提示，订单摘要仍展示', async () => {
    api.getOrder.mockResolvedValue({ data: makeOrder() })
    api.getPlanPrecheck.mockRejectedValue(new Error('服务暂时不可用'))

    const text = (await mountPage('9')).text()

    expect(text).toContain('排产前校验读取失败：服务暂时不可用')
    expect(text).toContain('SO20261218001')
    expect(text).toContain('作业规范版本状态未读取')
  })

  it('订单 ID 无效时不调用接口并提示', async () => {
    const wrapper = await mountPage('abc')

    expect(api.getOrder).not.toHaveBeenCalled()
    expect(api.getPlanPrecheck).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('订单参数无效')
  })
})
