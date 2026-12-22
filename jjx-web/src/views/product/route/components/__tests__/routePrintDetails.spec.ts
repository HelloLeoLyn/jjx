import { afterEach, describe, expect, it, vi } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import RouteProcessTable from '../RouteProcessTable.vue'
import ProductPrintSpecPanel from '@/views/engineering/product-spec/components/ProductPrintSpecPanel.vue'
import PrintPlateDetails from '@/components/printing/PrintPlateDetails.vue'
vi.mock('@/store/modules/user', () => ({ useUserStore: () => ({ hasPermission: () => false }) }))
vi.mock('@/views/engineering/product-spec/components/WorkSpecWorkflow.vue', () => ({ default: { template: '<div />' } }))
vi.mock('@/api/engineering/printingSearch', () => ({ printingSearchApi: { plate: vi.fn(), search: vi.fn() } }))
const wrappers: ReturnType<typeof mount>[] = []
afterEach(() => wrappers.splice(0).forEach(w => w.unmount()))
describe('工艺路线详情的印刷资料列', () => {
  it('详情与规范显示已保存的手改色号，清空后不回填旧值', async () => {
    const row = { itemId: 1, majorCategory: 'PRINT', processCategory: 'PANEL', processName: '面板印刷',
      customProcessParams: '{"colorNo":"C001"}', printRequirements: '{"styles":[{"versionId":3,"styleNo":"A","inkColor":"C099"}]}' }
    const detail = mount(RouteProcessTable, { props: { items: [row] as any }, global: { directives: { loading: {} } } })
    const panel = mount(ProductPrintSpecPanel, { props: { routingItems: [row], readOnly: true }, global: { directives: { loading: {} } } })
    wrappers.push(detail, panel); await flushPromises()
    const colorCell = (w: ReturnType<typeof mount>) => w.find('tbody tr').findAll('td')[1].text()
    expect(colorCell(detail.findComponent(ProductPrintSpecPanel))).toBe('C099')
    expect(colorCell(panel)).toBe('C099')
    const cleared = { ...row, printRequirements: '{"styles":[{"versionId":3,"styleNo":"A","inkColor":""}]}' }
    await detail.setProps({ items: [cleared] }); await panel.setProps({ routingItems: [cleared] }); await flushPromises()
    expect(colorCell(detail.findComponent(ProductPrintSpecPanel))).toBe('')
    expect(colorCell(panel)).toBe('')
  })
  it('历史规范显示快照色号，不从当前工序补值；多样式全部显示', async () => {
    const row = { majorCategory: 'PRINT', processCategory: 'PANEL', processName: '印刷',
      customProcessParams: '{"colorNo":"当前旧色"}', printRequirements: '{"styles":[{"inkColor":"当前色"}]}',
      printingSnapshot: { requirements: { styles: [{ inkColor: '历史色' }] } } }
    const w = mount(ProductPrintSpecPanel, { props: { routingItems: [row], readOnly: true }, global: { directives: { loading: {} } } })
    wrappers.push(w); await flushPromises()
    const color = () => w.find('tbody tr').findAll('td')[1].text()
    expect(color()).toBe('历史色')
    await w.setProps({ routingItems: [{ ...row, printingSnapshot: {} }] }); await flushPromises()
    expect(color()).toBe('-')
    await w.setProps({ routingItems: [{ ...row, printingSnapshot: { requirements: { styles: [{ inkColor: 'C002' }, { inkColor: 'C001' }] } } }] }); await flushPromises()
    expect(color()).toBe('C002 / C001')
  })
  it('仅显示网版及关联资料入口，不再平铺菲林、版本、网框和固定要求', async () => {
    const wrapper = mount(RouteProcessTable, { props: { items: [{ itemId: 1, majorCategory: 'PRINT', processCategory: 'PANEL', processName: '面板印刷', defaultPlateId: 4, defaultPlateNo: 'PLATE-004', artworkVersionId: 3, artworkNo: 'ART-03', artworkVersionNo: 'V1', printRequirements: '{"meshMin":100}', customProcessParams: '{"filmNo":"旧菲林文字"}' }] as any }, global: { directives: { loading: {} } } })
    wrappers.push(wrapper); await flushPromises()
    expect(wrapper.findComponent(ProductPrintSpecPanel).props('compactResources')).toBe(true)
    const headers = wrapper.findAll('th').map(th => th.text())
    expect(headers).toContain('菲林版本 / 网版'); expect(headers).toContain('关联资料')
    for (const old of ['菲林', '图案版本', '固定工艺要求', '建议网版 / 网框', '网版', '待关联网版']) expect(headers).not.toContain(old)
    expect(wrapper.text()).toContain('PLATE-004')
    expect(wrapper.findComponent(PrintPlateDetails).props('readOnly')).toBe(true)
    expect(wrapper.findComponent(PrintPlateDetails).props('showRequirements')).toBe(false)
    expect(wrapper.text()).not.toContain('旧菲林文字')
  })
})
