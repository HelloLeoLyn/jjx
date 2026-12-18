import { afterEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import SubmitProductionPreview from '../index.vue'

const api = vi.hoisted(() => ({
  getOrder: vi.fn(),
  getPlanPrecheck: vi.fn(),
}))

vi.mock('@/api/sales/order', () => ({
  orderApi: { getOrder: api.getOrder },
}))
vi.mock('@/api/production/planEntry', () => ({
  getPlanPrecheck: api.getPlanPrecheck,
  generateProductionPlan: vi.fn(),
}))

const wrappers: any[] = []
afterEach(() => {
  wrappers.splice(0).forEach((wrapper) => wrapper.unmount())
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
        quantity: 10,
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
    hardChecks: [],
    warnings: [],
    issues: [],
    semiPreview: { semiRows: [], errors: [] },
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
      {
        path: '/production-material/calculation',
        name: 'WorkOrderMaterialCalculationPreview',
        component: { template: '<div />' },
      },
    ],
  })
  await router.push(`/sales/order/submit-production/${orderId}`)
  await router.isReady()
  const pushSpy = vi.spyOn(router, 'push')
  const wrapper = mount(SubmitProductionPreview, { global: { plugins: [router] } })
  wrappers.push(wrapper)
  await flushPromises()
  await nextTick()
  return { wrapper, pushSpy }
}

describe('提交生产预览页用料计算入口（dev-20261218-004）', () => {
  it('用料计算按钮可见且启用，直接跳到现有用料计算页并传销售订单来源与订单 ID', async () => {
    api.getOrder.mockResolvedValue({ data: makeOrder() })
    api.getPlanPrecheck.mockResolvedValue({ data: makePrecheck() })

    const { wrapper, pushSpy } = await mountPage('9')
    const button = wrapper.findAll('button').find((item) => item.text().includes('用料计算'))

    expect(button).toBeTruthy()
    expect((button!.element as HTMLButtonElement).disabled).toBe(false)
    expect(wrapper.text()).not.toContain('待接入')

    await button!.trigger('click')

    expect(pushSpy).toHaveBeenCalledWith({
      path: '/production-material/calculation',
      query: { sourceType: 'salesOrder', orderId: '9' },
    })
  })

  it('订单 ID 无效时用料计算按钮不显示，也不会跳到空工单选择页', async () => {
    const { wrapper, pushSpy } = await mountPage('abc')
    const button = wrapper.findAll('button').find((item) => item.text().includes('用料计算'))

    expect(wrapper.text()).toContain('订单参数无效')
    expect(button).toBeUndefined()
    expect(pushSpy).not.toHaveBeenCalled()
  })
})
