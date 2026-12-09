import { afterEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { defineComponent, nextTick } from 'vue'
import ProductSpecPreview from '../ProductSpecPreview.vue'
import { normalizeWorkSpec } from '@/api/product/workSpec'
import type { DocsetData } from '../docset'

const mocks = vi.hoisted(() => ({ load: vi.fn(), plates: vi.fn() }))

vi.mock('element-plus/es/components/loading/style/css', () => ({}))
vi.mock('element-plus/theme-chalk/base.css', () => ({}))
vi.mock('element-plus/es/components/message/style/css', () => ({}))
vi.mock('element-plus/es/components/base/style/css', () => ({}))
vi.mock('element-plus/es/components/alert/style/css', () => ({}))
vi.mock('element-plus/es/components/button/style/css', () => ({}))
vi.mock('element-plus/es/components/checkbox/style/css', () => ({}))
vi.mock('element-plus/es/components/checkbox-group/style/css', () => ({}))
vi.mock('element-plus/es/components/select/style/css', () => ({}))
vi.mock('element-plus/es/components/option/style/css', () => ({}))
vi.mock('element-plus/es/components/dialog/style/css', () => ({}))
vi.mock('element-plus/es/components/table/style/css', () => ({}))
vi.mock('element-plus/es/components/table-column/style/css', () => ({}))
vi.mock('@/utils/request', () => ({ default: {} }))
vi.mock('@/components/product/ProductFilePreview.vue', () => ({ default: { template: '<div />' } }))
vi.mock('@/components/print/PrintToolbar.vue', () => ({ default: { template: '<div><slot name="actions" /></div>' } }))
vi.mock('@/api/product/film', () => ({ filmModelApi: { filmPlates: mocks.plates } }))
vi.mock('@/api/engineering/inkBatch', () => ({ inkBatchApi: { printRecords: vi.fn(async () => ({ data: [] })) } }))
vi.mock('../docset', async (original) => ({
  ...(await original<typeof import('../docset')>()),
  loadDocset: mocks.load,
  loadDocsetForVersion: mocks.load,
}))

const SheetsStub = defineComponent({
  name: 'SheetsStub',
  props: { pages: { type: Array, default: () => [] } },
  template: '<div class="sheets-stub" />',
})

function fixture(): DocsetData {
  return {
    product: { productCode: 'P1' },
    bom: { items: [] },
    routing: {
      items: [
        {
          routingItemId: 5,
          processName: '反印黑色',
          majorCategory: 'PRINT',
          processCategory: 'PANEL',
          printingSnapshot: {
            filmId: 1,
            filmNo: 'PF-1',
            filmStyleJson: { versionId: 1, styles: [{ styleId: 1, styleNo: 'ST-1', inkColor: '9001' }] },
            requirements: { meshMin: 300, meshMax: 300 },
          },
        },
      ],
    },
    workSpec: normalizeWorkSpec({}),
    files: [],
    warnings: [],
  } as unknown as DocsetData
}

const wrappers: ReturnType<typeof mount>[] = []
afterEach(() => {
  wrappers.splice(0).forEach((wrapper) => wrapper.unmount())
  vi.clearAllMocks()
})

function printRow(wrapper: any) {
  const pages = wrapper.findComponent(SheetsStub).props('pages') as any[]
  const page = pages.find((item) => item.kind === 'print')
  return page?.groups.flatMap((group: any) => group.rows).find((row: any) => row.routingItemId === 5)
}

describe('印刷规范网版放置区按色版带出', () => {  it('多候选默认最新放行的一版，切换后纸张跟着变', async () => {
    mocks.load.mockResolvedValue(fixture())
    mocks.plates.mockResolvedValue({
      data: [
        { plateId: 1, plateNo: 'A001-OLD', frameNo: 'A001', frameLocation: 'A区', releasedTime: '2026-12-01 10:00:00' },
        { plateId: 2, plateNo: 'A001-NEW', frameNo: 'A002', frameLocation: 'B区', releasedTime: '2026-12-09 10:00:00' },
      ],
    })
    const wrapper = mount(ProductSpecPreview, {
      props: { productId: 1, initialSections: ['spec', 'print'], initialTemplate: 'A' },
      global: { stubs: { ProductSpecSheets: SheetsStub } },
    })
    wrappers.push(wrapper)
    await flushPromises()
    expect(mocks.plates).toHaveBeenCalledWith(
      expect.objectContaining({ filmId: 1, requirements: expect.stringContaining('meshMin') })
    )
    const row = printRow(wrapper)
    expect(row.printingSnapshot.frameLocation).toBe('A002 / B区')
    const state = (wrapper.vm as any).$.setupState
    expect(state.plateChoices).toHaveLength(1)
    expect(state.plateChoices[0].selectedPlateId).toBe(2)
    state.applyPlateChoice(state.plateChoices[0], 1)
    await nextTick()
    expect(printRow(wrapper).printingSnapshot.frameLocation).toBe('A001 / A区')
  })

  it('详情预览按 paged 显示翻页条，默认单页、可切连续滚动', async () => {
    mocks.load.mockResolvedValue(fixture())
    mocks.plates.mockResolvedValue({ data: [] })
    const wrapper = mount(ProductSpecPreview, {
      props: { productId: 1, initialSections: ['spec', 'print'], initialTemplate: 'A', paged: true },
      global: { stubs: { ProductSpecSheets: SheetsStub } },
    })
    wrappers.push(wrapper)
    await flushPromises()
    expect(wrapper.find('.paper-pager').exists()).toBe(true)
    expect(wrapper.find('.paper-pager').text()).toContain('1 / ')
    expect(wrapper.find('.paper-stage').classes()).toContain('paged-mode')
    const state = (wrapper.vm as any).$.setupState
    state.continuousScroll = true
    await nextTick()
    expect(wrapper.find('.paper-stage').classes()).not.toContain('paged-mode')
  })
})
