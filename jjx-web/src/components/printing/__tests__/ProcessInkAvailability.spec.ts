import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import ProcessInkAvailability from '../ProcessInkAvailability.vue'
import { inkBatchApi } from '@/api/engineering/inkBatch'
vi.mock('@/api/engineering/inkBatch', () => ({ inkBatchApi: { list: vi.fn() } }))
const wrappers: ReturnType<typeof mount>[] = []
function render(props: Record<string, any>) { const w = mount(ProcessInkAvailability, { props }); wrappers.push(w); return w }
beforeEach(() => { vi.clearAllMocks(); vi.mocked(inkBatchApi.list).mockResolvedValue({ data: { records: [], total: 0 } } as any) })
afterEach(() => wrappers.splice(0).forEach(w => w.unmount()))
describe('路线与打样可用罐色号展示', () => {
  it('按多个工序样式分别查询且去重，不把拼接文本当成单个色号', async () => {
    render({ requirements: JSON.stringify({ styles: [{ inkColor: 'RED' }, { inkColor: 'BLUE' }, { inkColor: 'RED' }] }), colorNo: '旧色' })
    await flushPromises()
    expect(inkBatchApi.list).toHaveBeenCalledTimes(2)
    expect(inkBatchApi.list).toHaveBeenCalledWith(expect.objectContaining({ colorNo: 'RED' }))
    expect(inkBatchApi.list).toHaveBeenCalledWith(expect.objectContaining({ colorNo: 'BLUE' }))
  })
  it.each(['', null])('显式空覆盖%j不回退到旧色号或来源', async inkColor => {
    const w = render({ requirements: JSON.stringify({ styles: [{ styleId: 1, inkColor }] }), filmStyleJson: '[{"styleId":1,"colorNo":"RED"}]', colorNo: '旧色' })
    await flushPromises(); expect(inkBatchApi.list).not.toHaveBeenCalled(); expect(w.text()).toContain('请先填写色号')
  })
  it('新模型已有冻结色号可直接展示，选定样式缺色号时按身份取冻结来源', async () => {
    const w = render({ filmStyleJson: '{"styles":[{"styleId":1,"colorNo":"RED"},{"styleId":2,"colorNo":"BLUE"}]}' })
    await flushPromises(); expect(inkBatchApi.list).toHaveBeenCalledTimes(2)
    await w.setProps({ requirements: '{"styles":[{"styleId":2}]}' }); await flushPromises()
    expect(w.text()).toContain('BLUE'); expect(w.text()).not.toContain('RED')
    await w.setProps({ requirements: '{"styles":[{"styleId":99}]}' }); await flushPromises()
    expect(w.text()).toContain('请先填写色号')
  })
  it('坏资料不查询旧色冒充当前可用；修正后可继续查询', async () => {
    const w = render({ requirements: '{', colorNo: '旧色' }); await flushPromises()
    expect(w.text()).toContain('色号资料格式异常'); expect(inkBatchApi.list).not.toHaveBeenCalled()
    await w.setProps({ requirements: '{}', colorNo: 'RED' }); await flushPromises()
    expect(inkBatchApi.list).toHaveBeenCalledWith(expect.objectContaining({ colorNo: 'RED' }))
  })
})
