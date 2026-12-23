import { afterEach, describe, expect, it, vi } from 'vitest'
import { mount } from '@vue/test-utils'
import PrintSpecPaper from '../PrintSpecPaper.vue'
// 样式在 vitest 里不注入 jsdom（css: false），读 SFC 原文校验版式规则。
import paperSource from '../PrintSpecPaper.vue?raw'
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
const imagePlates = (count: number) => Array.from({ length: count }, (_, index) => ({
  url: `/api/system/attachment/download/${9000 + index}`,
  caption: index === 0 ? '印刷主图' : '1. 反印覆黑',
}))
const imagePage = (plates: { url: string; caption: string }[]) => ({
  groups: [{ label: '面板', symbol: '□', capacity: 2, rows: [{ processName: '反印覆黑' }], remark: '', plates }],
})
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
    // 印序默认 5 行（dev-20261211-035）：1 行数据也补满 5 行，rowspan 同步
    expect(w.find('.group-remark').attributes('rowspan')).toBe('5')
    expect(w.findAll('tbody tr')).toHaveLength(5)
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
    const plates = imagePlates(3)
    const w = render({ processName: '反印覆黑' }, imagePage(plates))
    expect(w.findAll('.group-image figcaption').map((node) => node.text())).toEqual([
      '印刷主图', '1. 反印覆黑', '1. 反印覆黑',
    ])
    expect(w.findAll('.group-image img').map((node) => node.attributes('src'))).toEqual(plates.map((plate) => plate.url))
    const empty = render({ processName: '反印覆黑' }, imagePage([]))
    expect(empty.find('.group-images').exists()).toBe(false)
  })
})
describe('图区两列等高带边框（dev-20261211-030）', () => {
  it('图注在图片上方、居中，图注文案不变', () => {
    const w = render({ processName: '反印覆黑' }, imagePage(imagePlates(3)))
    const figures = w.findAll('.group-image')
    expect(figures).toHaveLength(3)
    expect(figures.map((figure) => {
      expect(figure.element.firstElementChild?.tagName).toBe('FIGCAPTION')
      expect(figure.element.lastElementChild?.tagName).toBe('IMG')
      return figure.get('figcaption').text()
    })).toEqual(['印刷主图', '1. 反印覆黑', '1. 反印覆黑'])
    expect(paperSource).toMatch(/\.group-image\s*\{[^}]*text-align:\s*center/s)
  })
  it('图区固定两列 grid、1px 线宽边框，整块不跨页', () => {
    const w = render({ processName: '反印覆黑' }, imagePage(imagePlates(2)))
    expect(w.get('.group-images').classes()).toContain('group-images-grid')
    expect(paperSource).toMatch(/\.group-images-grid\s*\{[^}]*display:\s*grid/s)
    expect(paperSource).toMatch(/grid-template-columns:\s*repeat\(2,\s*1fr\)/)
    expect(paperSource).toMatch(/gap:\s*1px/)
    expect(paperSource).toMatch(/background:\s*#262626/i)
    expect(paperSource).toMatch(/border:\s*1px solid #262626/i)
    expect(paperSource).toMatch(/break-inside:\s*avoid/)
    expect(paperSource).toMatch(/print-color-adjust:\s*exact/)
    // 图片撑满格宽、高度按原比例自动，不压高不裁切；同高图格内图片上下居中
    expect(paperSource).toMatch(/\.group-image img\s*\{[^}]*width:\s*100%[^}]*height:\s*auto/s)
    expect(paperSource).toMatch(/\.group-image img\s*\{[^}]*margin-block:\s*auto/s)
    expect(paperSource).toMatch(/\.group-images-grid\s*\{[^}]*align-items:\s*stretch/s)
    expect(paperSource).not.toMatch(/max-height/)
    expect(paperSource).not.toMatch(/object-fit/)
  })
  it('3 张图排两行 2+1，第 3 张仍在左列，空位不拉满', () => {
    const w = render({ processName: '反印覆黑' }, imagePage(imagePlates(3)))
    const cells = Array.from(w.get('.group-images').element.children)
    expect(cells.map((cell) => cell.tagName)).toEqual(['FIGURE', 'FIGURE', 'FIGURE', 'DIV'])
    expect(cells.map((cell) => cell.className)).toEqual(['group-image', 'group-image', 'group-image', 'group-image-empty'])
    // 两列顺序排：第 3 张是第二行左列，右列由空位补齐（不把第 3 张拉满整行）
    const third = w.findAll('.group-image')[2]
    expect(cells[2]).toBe(third.element)
    expect(cells[3].classList.contains('group-image-empty')).toBe(true)
    const even = render({ processName: '反印覆黑' }, imagePage(imagePlates(2)))
    expect(even.findAll('.group-image')).toHaveLength(2)
    expect(even.find('.group-image-empty').exists()).toBe(false)
  })
  it('只有主图时仍占一列，另一列留空', () => {
    const w = render({ processName: '反印覆黑' }, {
      groups: [{ label: '面板', symbol: '□', capacity: 2, rows: [{ processName: '反印覆黑' }], remark: '',
        printImage: { url: '/api/system/attachment/download/9100', width: 100, height: 80 } }],
    })
    expect(w.findAll('.group-image')).toHaveLength(1)
    expect(w.find('.group-image figcaption').text()).toBe('印刷主图')
    expect(w.findAll('.group-images > .group-image-empty')).toHaveLength(1)
    expect(paperSource).not.toMatch(/grid-column:\s*span/)
  })
})

describe('印刷图区细调（dev-20261211-035）', () => {
  const rowsOf = (count: number) => Array.from({ length: count }, (_, i) => ({ processName: `工序${i + 1}` }))
  const pageOf = (rows: Record<string, any>[]) => ({
    groups: [{ label: '面板', symbol: '□', capacity: 8, rows, remark: '整组要求' }],
  })
  it('组内 3 行补空行渲染 5 行（含 2 空行），备注 rowspan=5', () => {
    const rows = rowsOf(3)
    const w = render(rows[0], pageOf(rows))
    const texts = w.findAll('tbody tr').map((tr) => tr.find('td').text())
    expect(texts).toEqual(['1. 工序1', '2. 工序2', '3. 工序3', '', ''])
    expect(texts.filter((text) => text === '')).toHaveLength(2)
    expect(w.find('.group-remark').attributes('rowspan')).toBe('5')
    expect(w.find('.remark-text').attributes('style')).toContain('height: 122px')
  })
  it('组内 7 行按实际渲染 7 行，备注 rowspan=7', () => {
    const rows = rowsOf(7)
    const w = render(rows[0], pageOf(rows))
    expect(w.findAll('tbody tr')).toHaveLength(7)
    const texts = w.findAll('tbody tr').map((tr) => tr.find('td').text())
    expect(texts[0]).toBe('1. 工序1')
    expect(texts[6]).toBe('7. 工序7')
    expect(texts).not.toContain('')
    expect(w.find('.group-remark').attributes('rowspan')).toBe('7')
    expect(w.find('.remark-text').attributes('style')).toContain('height: 174px')
  })
  it('图注紫红 #c0007a，图区顶边改由表格底边充当', () => {
    // css:false 不注入样式，按 SFC 原文断样式（行高字号不变也一并锁定）。
    expect(paperSource).toMatch(/\.group-image figcaption\s*\{[^}]*color:\s*#c0007a/is)
    expect(paperSource).toMatch(/\.group-image figcaption\s*\{[^}]*font-size:\s*10px/is)
    expect(paperSource).toMatch(/\.group-image figcaption\s*\{[^}]*line-height:\s*14px/is)
    expect(paperSource).toMatch(/\.group-images-grid\s*\{[^}]*border-top:\s*none/is)
    expect(paperSource).toMatch(/\.group-images\s*\{[^}]*margin:\s*0 0 4mm/is)
    // 渲染层用同一行数：rowspan 与备注高度也不再用 capacity
    expect(paperSource).toMatch(/rowspan="renderRowCount\(group\)"/)
    expect(paperSource).toContain('${renderRowCount(group) * 26 - 8}px')
    expect(paperSource).not.toMatch(/:rowspan="group\.capacity"/)
  })
})
