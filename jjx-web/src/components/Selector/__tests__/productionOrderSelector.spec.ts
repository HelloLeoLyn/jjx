import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import ProductionOrderSelector from '../ProductionOrderSelector.vue'

const api = vi.hoisted(() => ({
  getProductionOrderPage: vi.fn(),
  getProductionOrderDetail: vi.fn(),
}))
vi.mock('@/api/production/order', () => api)

const stubs = {
  ElSelect: {
    props: ['modelValue', 'disabled', 'loading'],
    template: '<div data-test="select"><slot /></div>',
  },
  ElOption: {
    props: ['value', 'label'],
    template: '<div class="option" :data-value="value">{{ label }}</div>',
  },
}
const order = (over: Record<string, unknown> = {}) => ({
  orderId: '11',
  orderNo: 'WO11',
  productName: '产品A',
  orderStatus: 6,
  statusLabel: '进行中',
  ...over,
})
const wrappers: ReturnType<typeof mount>[] = []

async function render(modelValue: number | string | null = null) {
  const wrapper = mount(ProductionOrderSelector, {
    props: { modelValue },
    global: { stubs },
  })
  wrappers.push(wrapper)
  await flushPromises()
  return wrapper
}

beforeEach(() => {
  vi.clearAllMocks()
  api.getProductionOrderPage.mockResolvedValue({
    data: { records: [order(), order({ orderId: '12', orderNo: 'WO12', orderStatus: 9, statusLabel: '已取消' })] },
  })
  api.getProductionOrderDetail.mockResolvedValue({ data: order({ orderId: '99', orderNo: 'WO99' }) })
})
afterEach(() => wrappers.splice(0).forEach((wrapper) => wrapper.unmount()))

it('按工单号搜索只查生产工单，显示工单号/产品/状态并排除已取消', async () => {
  const wrapper = await render()
  expect(api.getProductionOrderPage).toHaveBeenCalledWith(
    expect.objectContaining({ pageNum: 1, pageSize: 20, orderType: 'WORK_ORDER', orderNo: undefined })
  )
  const options = wrapper.findAll('.option')
  expect(options).toHaveLength(1)
  expect(options[0].text()).toBe('WO11 · 产品A · 进行中')
  ;(wrapper.vm as any).onChange('11')
  expect(wrapper.emitted('update:modelValue')?.[0]).toEqual([11])
  expect(wrapper.emitted('change')?.[0][0]).toMatchObject({ orderId: '11', orderNo: 'WO11' })
})

it('带入工单号不在当前页时读取详情回显，并保留选择', async () => {
  const wrapper = await render(99)
  expect(api.getProductionOrderDetail).toHaveBeenCalledWith('99')
  expect(wrapper.vm.displayOptions.map((item) => item.orderNo)).toContain('WO99')
})

it('清空选择时发出 undefined', async () => {
  const wrapper = await render()
  ;(wrapper.vm as any).onChange(null)
  expect(wrapper.emitted('update:modelValue')?.[0]).toEqual([undefined])
  expect(wrapper.emitted('change')?.[0][0]).toBeNull()
})
