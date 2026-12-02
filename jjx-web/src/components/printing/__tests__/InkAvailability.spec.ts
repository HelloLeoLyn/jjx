import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import InkAvailability from '../InkAvailability.vue'
import { inkBatchApi } from '@/api/engineering/inkBatch'
vi.mock('@/api/engineering/inkBatch', () => ({ inkBatchApi: { list: vi.fn() } }))
const wrappers: ReturnType<typeof mount>[] = []
function render(colorNo = 'RED') { const wrapper = mount(InkAvailability, { props: { colorNo } }); wrappers.push(wrapper); return wrapper }
beforeEach(() => { vi.clearAllMocks(); vi.mocked(inkBatchApi.list).mockResolvedValue({ data: { records: [], total: 0 } } as any) })
afterEach(() => wrappers.splice(0).forEach(wrapper => wrapper.unmount()))
describe('工序色号可用油墨罐只读核验', () => {
  it('展示同色可用罐、剩余和数量，不把查询结果写成工序绑定', async () => {
    vi.mocked(inkBatchApi.list).mockResolvedValue({ data: { records: [{ batchId: 1, tankNo: '红罐A', remainingGrams: 12 }, { batchId: 2, tankNo: '红罐B', remainingGrams: 8 }], total: 21 } } as any)
    const wrapper = render(); await flushPromises()
    expect(wrapper.text()).toContain('红罐A · 剩余 12g'); expect(wrapper.text()).toContain('21 个可用罐'); expect(wrapper.text()).toContain('完整清单')
    expect(wrapper.emitted()).toEqual({})
  })
  it('换色、清空与卸载使旧响应失效，空色不查询全部罐', async () => {
    let resolveOld!: (value: any) => void
    vi.mocked(inkBatchApi.list).mockReturnValueOnce(new Promise(resolve => { resolveOld = resolve }) as any)
    const wrapper = render(); await wrapper.setProps({ colorNo: 'BLUE' }); await flushPromises()
    resolveOld({ data: { records: [{ batchId: 1, tankNo: '旧红罐', remainingGrams: 9 }], total: 1 } }); await flushPromises()
    expect(wrapper.text()).not.toContain('旧红罐'); expect(wrapper.text()).toContain('BLUE 暂无可用油墨罐')
    await wrapper.setProps({ colorNo: ' ' }); await flushPromises(); expect(wrapper.text()).toContain('请先填写色号')
    expect(inkBatchApi.list).toHaveBeenCalledTimes(2)
  })
  it('查询失败明确提示且允许重试，不报齐全', async () => {
    vi.mocked(inkBatchApi.list).mockRejectedValueOnce(new Error('查询中断'))
    const wrapper = render(); await flushPromises(); expect(wrapper.text()).toContain('查询中断'); expect(wrapper.text()).not.toContain('暂无')
    await wrapper.find('button').trigger('click'); await flushPromises(); expect(wrapper.text()).toContain('暂无可用油墨罐')
  })
})
