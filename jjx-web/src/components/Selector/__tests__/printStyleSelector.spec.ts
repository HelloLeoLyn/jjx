import { afterEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import PrintStyleSelector from '../PrintStyleSelector.vue'
import EditableSearchSelect from '../EditableSearchSelect.vue'
import { printingSearchApi } from '@/api/engineering/printingSearch'

vi.mock('@/api/engineering/printingSearch', () => ({ printingSearchApi: { search: vi.fn() } }))
vi.mock('element-plus', () => ({ ElMessage: { warning: vi.fn() }, ElButton: { template: '<button><slot /></button>' } }))
const candidate = { plateId: 4, plateNo: 'P4', versionId: 3, artworkNo: 'F1', versionNo: 'V2', styleNo: 'A', styleName: '文字', inkColor: 'RED', availability: true }
const wrappers: ReturnType<typeof mount>[] = []
afterEach(() => { wrappers.splice(0).forEach(w => w.unmount()); vi.useRealTimers(); vi.clearAllMocks() })
function open() {
  const w = mount(PrintStyleSelector, { global: { stubs: { EditableSearchSelect: { template: '<div><slot name="option" v-for="item in options" :item="item" /><slot name="footer" /></div>', props: ['options', 'total', 'modelValue', 'displayValue', 'failed'] } } } })
  wrappers.push(w); return w
}
describe('网版内菲林样式选择器', () => {
  it('按样式展示并直接选中，用网版版本样式组合身份区分同一网版两项', async () => {
    vi.useFakeTimers()
    vi.mocked(printingSearchApi.search).mockResolvedValue({ data: { records: [candidate, { ...candidate, styleNo: 'B', styleName: '图标' }], total: 2 } } as any)
    const w = open(); const select = w.findComponent(EditableSearchSelect)
    select.vm.$emit('search', 'F1'); await vi.advanceTimersByTimeAsync(300); await flushPromises()
    expect(printingSearchApi.search).toHaveBeenCalledWith({ q: 'F1', scene: 'STYLE', pageNum: 1, pageSize: 10 })
    const options = select.props('options') as any[]
    expect(options.map(o => o.selectionKey)).toEqual(['4:3:A', '4:3:B'])
    expect(w.text()).toContain('文字'); expect(w.text()).toContain('图标')
    select.vm.$emit('select', options[1]); expect(w.emitted('select')?.[0][0]).toMatchObject({ styleNo: 'B', plateId: 4 })
    select.vm.$emit('select', { ...candidate, availability: false })
    select.vm.$emit('select', { ...candidate, plateId: undefined })
    expect(w.emitted('select')).toHaveLength(1)
    select.vm.$emit('clear'); expect(w.emitted('clear')).toHaveLength(1)
  })
  it('翻页保留前页候选，晚到搜索不覆盖新结果，失败可重试', async () => {
    vi.useFakeTimers()
    let finishOld: (value: any) => void = () => {}
    vi.mocked(printingSearchApi.search).mockImplementationOnce(() => new Promise(resolve => { finishOld = resolve }))
      .mockResolvedValueOnce({ data: { records: Array.from({ length: 10 }, (_, i) => ({ ...candidate, styleNo: String(i) })), total: 11 } } as any)
      .mockResolvedValueOnce({ data: { records: [{ ...candidate, styleNo: '10' }], total: 11 } } as any)
    const w = open(); const select = w.findComponent(EditableSearchSelect)
    select.vm.$emit('search', '旧词'); await vi.advanceTimersByTimeAsync(300)
    select.vm.$emit('search', '新词'); await vi.advanceTimersByTimeAsync(300); await flushPromises()
    finishOld({ data: { records: [], total: 0 } }); await flushPromises()
    expect(select.props('options')).toHaveLength(10)
    select.vm.$emit('load-more'); await flushPromises()
    expect(select.props('options')).toHaveLength(11)
    expect(printingSearchApi.search).toHaveBeenLastCalledWith({ q: '新词', scene: 'STYLE', pageNum: 2, pageSize: 10 })
    vi.mocked(printingSearchApi.search).mockRejectedValueOnce(new Error('offline'))
    select.vm.$emit('search', '重试'); await vi.advanceTimersByTimeAsync(300); await flushPromises()
    expect(select.props('failed')).toBe(true)
    vi.mocked(printingSearchApi.search).mockResolvedValueOnce({ data: { records: [candidate], total: 1 } } as any)
    await w.find('button').trigger('click'); await flushPromises()
    expect(select.props('failed')).toBe(false); expect(select.props('options')).toHaveLength(1)
  })
})
