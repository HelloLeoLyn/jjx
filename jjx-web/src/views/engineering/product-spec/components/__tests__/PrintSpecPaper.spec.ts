import { afterEach, describe, expect, it, vi } from 'vitest'
import { mount } from '@vue/test-utils'
import PrintSpecPaper from '../PrintSpecPaper.vue'
import type { DocPage } from '../docset'

const { measure } = vi.hoisted(() => ({ measure: vi.fn() }))
vi.mock('../useWorkSpecOverflow', () => ({ useWorkSpecOverflow: () => ({ measure }) }))
const wrappers: ReturnType<typeof mount>[] = []
afterEach(() => { wrappers.splice(0).forEach(w => w.unmount()); vi.clearAllMocks() })
function render(row: Record<string, any>, overrides: Partial<DocPage> = {}) {
  const page = { key: 'print-0', section: 'print', title: '印刷规范', kind: 'print', showFilm: true,
    groups: [{ label: '面板', symbol: '□', capacity: 2, rows: [row], remark: '整组要求' }], ...overrides } as DocPage
  const w = mount(PrintSpecPaper, { props: { page } }); wrappers.push(w); return w
}
const values = (w: ReturnType<typeof mount>) => w.find('tbody tr').findAll('td').map(cell => cell.text())
describe('印刷规范五栏纸张', () => {
  it('共用取值保留多样式顺序，异常资料明确标记且不改变五栏', () => {
    const w = render({ printRequirements: '{"styles":[{"inkColor":"C002"},{"inkColor":"C001"},{"inkColor":"C002"}]}', customProcessParams: '{"colorNo":"旧值"}' })
    expect(values(w)[1]).toBe('C002 / C001')
    const invalid = render({ printRequirements: '{bad', customProcessParams: '{"colorNo":"旧值"}' })
    expect(values(invalid)[1]).toBe('色号未核验')
    expect(invalid.findAll('th').map(th => th.text())).toEqual(['□ 面板印序', '色号', '油墨放置区', '网版放置区', '备注'])
  })
  it('存在旧菲林字段仍只显示原五栏，印序不拼接版本及工艺参数', () => {
    const w = render({ processName: 'YL1025-F011', customProcessParams: JSON.stringify({ colorNo: 'C001', inkNo: 'XX', screenNo: '框01', filmNo: '不应加列' }),
      artworkVersionId: 10, artworkNo: '不应打印的图案', printRequirements: '{"meshMin":100}' })
    expect(w.findAll('th').map(th => th.text())).toEqual(['□ 面板印序', '色号', '油墨放置区', '网版放置区', '备注'])
    expect(w.findAll('col')).toHaveLength(5)
    expect(values(w)).toEqual(['1. YL1025-F011', 'C001', 'XX', '', '整组要求'])
    expect(w.text()).not.toContain('图案版本'); expect(w.text()).not.toContain('100')
    expect(w.find('.group-remark').attributes('rowspan')).toBe('2')
    expect(w.findAll('tbody tr')).toHaveLength(2)
  })
  it('当前样式读取工序色号，网版放置区仅显示网框位置', async () => {
    const row = { processName: '手改印序', customProcessParams: '{"inkNo":"INK-1","colorNo":"过期色号"}', defaultPlateId: 3, defaultPlateNo: 'P3', defaultFrameNo: 'F3', frameLocation: 'A001',
      printRequirements: JSON.stringify({ styles: [{ versionId: 1, styleNo: 'S1', inkColor: 'LOCAL' }] }) }
    const w = render(row)
    expect(values(w)).toEqual(['1. 手改印序', 'LOCAL', 'INK-1', 'A001', '整组要求'])
    row.printRequirements = JSON.stringify({ styles: [{ versionId: 1, styleNo: 'S1', inkColor: '' }] })
    await w.setProps({ page: { ...w.props('page'), groups: [{ ...w.props('page').groups![0], rows: [row] }] } })
    expect(values(w)[1]).toBe('')
  })
  it('发布快照的名称色号油墨网版优先，缺失历史资料不读取当前值', () => {
    const current = { processName: '当前名', customProcessParams: '{"inkNo":"当前油墨","screenNo":"当前框"}', defaultPlateNo: '当前版',
      printRequirements: '{"styles":[{"inkColor":"当前色"}]}' }
    const w = render({ ...current, printingSnapshot: { processName: '历史名', customProcessParams: '{"inkNo":"旧油墨"}', defaultPlateId: 2,
      defaultPlateNo: '旧版', defaultFrameNo: '旧框', frameLocation: 'B002', requirements: { styles: [{ inkColor: '旧色' }] } } })
    expect(values(w)).toEqual(['1. 历史名', '旧色', '旧油墨', 'B002', '整组要求'])
    expect(w.text()).not.toContain('当前')
    const missing = render({ ...current, printingSnapshot: {} })
    expect(values(missing).slice(0, 4)).toEqual(['1.', '', '', ''])
  })
  it('续页序号、整组备注附页标记和测量入口保持可用', () => {
    const w = render({ processName: '续页工序' }, { continuation: 1 })
    expect(values(w)[0]).toBe('3. 续页工序')
    expect(w.find('.remark-text').attributes('data-overflow-repeat')).toBe('true')
    expect(w.find('.cell-text').attributes('data-overflow-title')).toBe('面板印刷第3道 · 印序')
    ;(w.vm as any).measure(); expect(measure).toHaveBeenCalledTimes(1)
  })
  it('图区按 plates 列表出主图与逐行色版图，空列表不占位', () => {
    const plates = [
      { url: '/api/system/attachment/download/9000', caption: '印刷主图' },
      { url: '/api/system/attachment/download/9001', caption: '1. 反印覆黑' },
      { url: '/api/system/attachment/download/9002', caption: '1. 反印覆黑' },
    ]
    const w = render({ processName: '反印覆黑' }, {
      groups: [{ label: '面板', symbol: '□', capacity: 2, rows: [{ processName: '反印覆黑' }], remark: '', plates }],
    })
    expect(w.findAll('.group-image figcaption').map((node) => node.text())).toEqual([
      '印刷主图', '1. 反印覆黑', '1. 反印覆黑',
    ])
    expect(w.findAll('.group-image img').map((node) => node.attributes('src'))).toEqual(plates.map((plate) => plate.url))
    const empty = render({ processName: '反印覆黑' }, {
      groups: [{ label: '面板', symbol: '□', capacity: 2, rows: [{ processName: '反印覆黑' }], remark: '', plates: [] }],
    })
    expect(empty.find('.group-images').exists()).toBe(false)
  })
})
