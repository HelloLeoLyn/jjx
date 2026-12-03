import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import actionsSource from '@/views/production/order/components/OrderTableActions.vue?raw'
import PrintRoute from '../../print.vue'
import ts from 'typescript'
import ProductSpecPreview from '../ProductSpecPreview.vue'
import InkMixingPaper from '../InkMixingPaper.vue'
import { inkColorRequirements, inkUsageTotal, makePages, type DocsetData } from '../docset'
import { normalizeWorkSpec } from '@/api/product/workSpec'
import type { InkUsage } from '@/api/engineering/inkUsage'

const mocks = vi.hoisted(() => ({ load: vi.fn(), list: vi.fn(), route: { params: { productId: '1' }, query: { versionId: '2', orderId: '21' } } }))
vi.mock('@/utils/request', () => ({ default: {} }))
vi.mock('@/api/engineering/inkUsage', () => ({ inkUsageApi: { list: mocks.list } }))
vi.mock('../docset', async original => ({
  ...(await original<typeof import('../docset')>()),
  loadDocset: mocks.load, loadDocsetForVersion: mocks.load,
}))
vi.mock('../ProductSpecSheets.vue', () => ({ default: { props: ['pages'], template: '<div class="doc-sheets" />' } }))
vi.mock('@/components/print/PrintToolbar.vue', () => ({ default: { template: '<div><slot name="actions" /></div>' } }))
vi.mock('@/components/product/ProductFilePreview.vue', () => ({ default: { template: '<div />' } }))
vi.mock('vue-router', () => ({ useRoute: () => mocks.route }))
vi.mock('element-plus', () => {
  const stub = { template: '<div><slot /><slot name="actions" /></div>' }
  return { ElMessage: { error: vi.fn(), warning: vi.fn() }, ElButton: stub, ElSelect: stub, ElOption: stub, ElAlert: stub,
    ElCheckbox: stub, ElCheckboxGroup: stub, ElSwitch: stub, ElLink: stub, ElEmpty: stub, ElInputNumber: stub, ElTooltip: stub, ElPopover: stub, ElCollapse: stub, ElCollapseItem: stub, ElLoadingDirective: {} }
})
const wrappers: ReturnType<typeof mount>[] = []
afterEach(() => { wrappers.splice(0).forEach(w => w.unmount()); vi.restoreAllMocks() })
function data(): DocsetData {
  return { product: { productCode: 'P1' }, bom: {}, routing: { items: [] }, files: [], warnings: [], workSpec: normalizeWorkSpec({}) }
}
function usage(id: number, grams = 0.1, orderId = 21): InkUsage {
  return { usageId: id, orderId, orderNo: `MO${orderId}`, batchId: id, tankNo: `T${id}`, colorNo: 'C1', grams, usedBy: '登记甲', usedAt: '2026-12-03 10:20:30' }
}
function preview(orderId?: number) {
  const w = mount(ProductSpecPreview, { props: { productId: 1, versionId: 2, orderId, initialSections: ['ink'] }, global: { stubs: { ElCheckboxGroup: { template: '<div><slot /></div>' } } } })
  wrappers.push(w)
  return w
}
const state = (w: ReturnType<typeof mount>) => (w.vm as any).$.setupState
beforeEach(() => { mocks.load.mockReset().mockImplementation(async () => data()); mocks.list.mockReset().mockResolvedValue({ data: [usage(1)] }) })

describe('工单实际用墨打印', () => {
  it('独立打印路由把URL中的orderId和versionId传给预览组件', () => {
    const w = mount(PrintRoute, { shallow: true }); wrappers.push(w)
    expect(w.findComponent(ProductSpecPreview).props('orderId')).toBe(21)
    expect(w.findComponent(ProductSpecPreview).props('versionId')).toBe(2)
  })
  it('工单加载真实用墨字段，保留orderId打开独立打印窗口', async () => {
    const open = vi.spyOn(window, 'open').mockImplementation(() => null)
    const w = preview(21)
    await flushPromises()
    expect(mocks.list).toHaveBeenCalledWith(21)
    expect(state(w).canPrint).toBe(true)
    const page = state(w).pages[0]
    const paper = mount(InkMixingPaper, { props: { productCode: 'P1', inkData: page.inkData } })
    wrappers.push(paper)
    for (const text of ['油墨调配记录表', 'T1', 'C1', '0.1', '登记甲', '2026-12-03 10:20:30', '0.100']) expect(paper.text()).toContain(text)
    await state(w).printDocuments()
    const url = new URL(String(open.mock.calls[0][0]), 'https://example.test')
    expect(url.searchParams.get('orderId')).toBe('21')
    expect(url.searchParams.get('versionId')).toBe('2')
  })
  it('多页记录不丢失，合计使用整数毫克，不使用配方或剩余量', () => {
    const d = data(); d.inkUsage = { orderId: 21, records: Array.from({ length: 49 }, (_, i) => usage(i + 1, i === 0 ? 0.2 : 0.1)) }
    const pages = makePages(d, ['ink'], [], {})
    expect(pages).toHaveLength(4)
    expect(pages.flatMap(p => p.inkData!.usages!).map(row => row.usageId)).toEqual(d.inkUsage.records.map(row => row.usageId))
    expect(pages.every(p => p.inkData!.totalGrams === '5.000')).toBe(true)
    expect(inkUsageTotal([usage(1, 0.1), usage(2, 0.2)])).toBe('0.300')
  })
  it('长罐号、色号和登记人自动减少每页行数且不截断', () => {
    const d = data(); d.inkUsage = { orderId: 21, records: Array.from({ length: 8 }, (_, i) => ({ ...usage(i + 1), tankNo: '长罐'.repeat(32), colorNo: '长色'.repeat(50), usedBy: '登记'.repeat(32) })) }
    const pages = makePages(d, ['ink'], [], {})
    expect(pages).toHaveLength(3)
    expect(pages.flatMap(p => p.inkData!.usages!)).toEqual(d.inkUsage.records)
  })
  it('有工单无记录保持实际用墨表，查询失败与跨工单记录阻止打印', async () => {
    mocks.list.mockResolvedValueOnce({ data: [] })
    const empty = preview(21); await flushPromises()
    const paper = mount(InkMixingPaper, { props: { inkData: state(empty).pages[0].inkData } }); wrappers.push(paper)
    expect(paper.text()).toContain('暂无实际用墨记录'); expect(paper.text()).toContain('0.000')
    expect(paper.text()).not.toContain('色号需求表')
    mocks.list.mockRejectedValueOnce(new Error('无查看权限'))
    const failed = preview(21); await flushPromises()
    expect(state(failed).error).toContain('工单实际用墨读取失败'); expect(state(failed).canPrint).toBe(false)
    mocks.list.mockResolvedValueOnce({ data: [usage(2, 1, 99)] })
    const mismatch = preview(21); await flushPromises()
    expect(state(mismatch).error).toContain('与当前工单不一致'); expect(state(mismatch).canPrint).toBe(false)
  })
  it('无工单不请求用墨，冻结色号优先且显式空值不回退当前色号', async () => {
    const w = preview(); await flushPromises()
    expect(mocks.list).not.toHaveBeenCalled()
    expect(state(w).pages[0].title).toBe('色号需求表')
    const rows = inkColorRequirements([{ majorCategory: 'PRINT', children: [
      { processName: '面板', printRequirements: { styles: [{ inkColor: '当前色' }] }, printingSnapshot: { requirements: { styles: [{ inkColor: '历史色' }] } } },
      { processName: '线路', customProcessParams: { colorNo: '旧色' }, printingSnapshot: { requirements: { styles: [{ inkColor: '' }] } } },
      { processName: '异常', printRequirements: '{bad' },
    ] }])
    expect(rows.map(row => row.colorNo)).toEqual(['历史色', '未记录色号', '色号未核验'])
  })
  it('切换工单后旧请求不能覆盖新工单记录，无效工单不退回需求表', async () => {
    let resolveOld!: (value: any) => void
    mocks.list.mockImplementationOnce(() => new Promise(resolve => { resolveOld = resolve }))
    const w = preview(21); await flushPromises()
    mocks.list.mockResolvedValueOnce({ data: [usage(2, 1, 22)] })
    await w.setProps({ orderId: 22 }); await flushPromises()
    resolveOld({ data: [usage(1)] }); await flushPromises()
    expect(state(w).data.inkUsage.orderId).toBe(22)
    await w.setProps({ orderId: NaN }); await flushPromises()
    expect(state(w).canPrint).toBe(false); expect(state(w).error).toContain('工单ID无效')
  })
  it('实际工单打印动作携带当前工单ID，未绑定版本仍被阻止', () => {
    const source = actionsSource
    const fn = source.slice(source.indexOf('function handlePrintWorkSpec()'), source.indexOf('</script>'))
    const js = ts.transpile(fn, { target: ts.ScriptTarget.ES2022 })
    const open = vi.fn(), alert = vi.fn()
    const run = (order: any) => new Function('props', 'window', 'ElMessageBox', js + ';handlePrintWorkSpec()')({ order }, { open }, { alert })
    run({ orderId: 21, workSpecVersionId: 8, productId: 1 })
    const url = new URL(open.mock.calls[0][0], 'https://example.test')
    expect(url.searchParams.get('orderId')).toBe('21'); expect(url.searchParams.get('versionId')).toBe('8')
    run({ orderId: 22, productId: 1 }); expect(open).toHaveBeenCalledTimes(1); expect(alert).toHaveBeenCalledTimes(1)
  })
})
