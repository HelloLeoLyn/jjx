import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import KitPage from '../index.vue'
import { printingKitApi } from '@/api/production/printingKit'
vi.mock('@/api/production/printingKit', () => ({ printingKitApi: { shortages: vi.fn(), productPrecheck: vi.fn(), orderKit: vi.fn() } }))
const usageMocks = vi.hoisted(() => ({ record: vi.fn(), list: vi.fn() }))
const message = vi.hoisted(() => ({ success: vi.fn(), warning: vi.fn(), error: vi.fn() }))
vi.mock('@/api/engineering/inkUsage', () => ({ inkUsageApi: usageMocks }))
vi.mock('@/api/engineering/inkBatch', () => ({ inkBatchApi: { list: vi.fn() } }))
vi.mock('element-plus', async original => ({
  ...(await original<typeof import('element-plus')>()),
  ElMessage: message,
  ElMessageBox: { prompt: vi.fn() },
}))
const routerPush = vi.hoisted(() => vi.fn())
vi.mock('vue-router', async original => ({ ...(await original<typeof import('vue-router')>()), useRouter: () => ({ push: routerPush }) }))
vi.mock('@/components/Selector/ProductSelector.vue', () => ({ default: { name: 'ProductSelector', props: ['modelValue'], emits: ['update:modelValue'], template: '<div />' } }))
const wrappers: ReturnType<typeof mount>[] = []
beforeEach(() => {
  vi.clearAllMocks()
  vi.mocked(printingKitApi.shortages).mockResolvedValue({ data: [] } as any)
  vi.mocked(printingKitApi.orderKit).mockResolvedValue({ data: { orderId: 11, orderNo: 'WO11' } } as any)
  usageMocks.list.mockResolvedValue({ data: [] })
})
afterEach(() => wrappers.splice(0).forEach(wrapper => wrapper.unmount()))
describe('产品油墨预检及台账完整工序归属', () => {
  it('发起需求只传工单ID，色号由需求页读取冻结快照', async () => {
    const wrapper = mount(KitPage); wrappers.push(wrapper); await flushPromises()
    const s = (wrapper.vm as any).$.setupState; s.orderId = 11; s.openInkDemand()
    expect(routerPush).toHaveBeenCalledWith({ path: '/ink/demand', query: { create: '1', orderId: '11' } })
  })
  it('产品预检显示油墨色号和罐数，异常显示未核验', async () => {
    vi.mocked(printingKitApi.productPrecheck).mockResolvedValueOnce({ data: { verified: true, inkVerified: true, ok: false, gaps: [{ resourceType: 'INK' }], items: [{ resourceType: 'INK', resourceCode: 'BLUE', resourceName: '色号 BLUE', need: 1, available: 2, gap: 0 }] } } as any)
    const wrapper = mount(KitPage); wrappers.push(wrapper); await flushPromises()
    wrapper.findComponent({ name: 'ProductSelector' }).vm.$emit('update:modelValue', 2); await flushPromises()
    const button = wrapper.findAll('button').find(item => item.text() === '预检')!
    await button.trigger('click'); await flushPromises()
    expect(wrapper.text()).toContain('BLUE'); expect(wrapper.text()).toContain('2 罐'); expect(printingKitApi.productPrecheck).toHaveBeenCalledWith(2)
    vi.mocked(printingKitApi.productPrecheck).mockResolvedValueOnce({ data: { verified: true, inkVerified: false, inkMessage: '油墨需求未核验，请重试', ok: false, items: [], gaps: [] } } as any)
    await button.trigger('click'); await flushPromises(); expect(wrapper.text()).toContain('油墨需求未核验，请重试'); expect(wrapper.text()).not.toContain('印刷资料预检齐全')
  })
  it('缺口台账逐项展示完整长工序名称，旧单工序回退可读', async () => {
    const longName = '完整印刷工序归属'.repeat(20)
    vi.mocked(printingKitApi.shortages).mockResolvedValue({ data: [
      { id: 1, resourceType: 'INK', status: 0, resourceCode: 'BLUE', processName: '截断旧摘要', processRefs: [{ routingItemId: 11, processName: longName }, { routingItemId: 12, processName: '第二道印刷' }] },
      { id: 2, resourceType: 'INK', status: 1, processName: '旧工序', routingItemId: 13 },
    ] } as any)
    const wrapper = mount(KitPage); wrappers.push(wrapper); await flushPromises()
    expect(wrapper.text()).toContain(longName); expect(wrapper.text()).toContain('第二道印刷'); expect(wrapper.text()).toContain('旧工序'); expect(wrapper.text()).not.toContain('截断旧摘要')
  })
  it('记用墨成功后提示需求回填并刷新工单用墨', async () => {
    usageMocks.record.mockResolvedValue({ data: { usageId: 1, demandBackfill: { backfilledGrams: 2 } } })
    const wrapper = mount(KitPage)
    wrappers.push(wrapper)
    await flushPromises()
    const s = (wrapper.vm as any).$.setupState
    s.orderId = 11
    s.orderKit = { orderId: 11, orderNo: 'WO11' }
    s.usageBatchId = 5
    s.usageGrams = 2
    await s.saveUsage()
    expect(usageMocks.record).toHaveBeenCalledWith(
      expect.objectContaining({ orderId: 11, batchId: 5, grams: 2 })
    )
    expect(message.success).toHaveBeenCalledWith('用墨已登记，需求已回填 2.000 g')
    expect(printingKitApi.orderKit).toHaveBeenCalledWith(11)
    expect(usageMocks.list).toHaveBeenCalledWith(11)
    expect(s.usageVisible).toBe(false)
  })
  it('无需求回填时保持原提示，不虚构回填量', async () => {
    usageMocks.record.mockResolvedValue({ data: { usageId: 2 } })
    const wrapper = mount(KitPage)
    wrappers.push(wrapper)
    await flushPromises()
    const s = (wrapper.vm as any).$.setupState
    s.orderId = 11
    s.orderKit = { orderId: 11, orderNo: 'WO11' }
    s.usageBatchId = 5
    s.usageGrams = 1
    await s.saveUsage()
    expect(message.success).toHaveBeenCalledWith('用墨已登记，罐剩余量已扣减')
    expect(message.success).not.toHaveBeenCalledWith(expect.stringContaining('需求已回填'))
  })
})
