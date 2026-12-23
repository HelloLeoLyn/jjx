import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { ElMessageBox } from 'element-plus'
import Plates from '../plates/index.vue'
import Operations from '@/components/printing/ScreenPlateOperations.vue'

const push = vi.hoisted(() => vi.fn())
vi.mock('vue-router', () => ({
  useRouter: () => ({ push }),
  useRoute: () => ({ query: {} }),
  createRouter: () => ({ push: vi.fn(), replace: vi.fn(), beforeEach: vi.fn(), afterEach: vi.fn(), onError: vi.fn() }),
  createWebHistory: () => ({}),
}))

const api = vi.hoisted(() => ({
  listProductPage: vi.fn(),
  copies: vi.fn(),
  plates: vi.fn(),
  frames: vi.fn(),
  createPlate: vi.fn(),
  washPlate: vi.fn(),
  scrapPlate: vi.fn(),
  plateImpact: vi.fn(),
  plateDetail: vi.fn(),
  releasePlate: vi.fn(),
  failPlate: vi.fn(),
}))

vi.mock('@/api/product', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/api/product')>()),
  listProductPage: api.listProductPage,
}))
vi.mock('@/api/product/film', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/product/film')>()
  return {
    ...actual,
    filmModelApi: { ...actual.filmModelApi, copies: api.copies, plates: api.plates },
  }
})
vi.mock('@/api/engineering/resource', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/engineering/resource')>()
  return {
    ...actual,
    engineeringResourceApi: {
      ...actual.engineeringResourceApi,
      listPrintFrames: api.frames,
      createPrintPlate: api.createPlate,
      washPrintPlate: api.washPlate,
      scrapPrintPlate: api.scrapPlate,
      printPlateImpact: api.plateImpact,
      getPrintPlate: api.plateDetail,
      releasePrintPlate: api.releasePlate,
      failPrintPlate: api.failPlate,
    },
  }
})

const global = {
  stubs: {
    ElDrawer: { props: ['modelValue'], template: '<div v-if="modelValue"><slot /></div>' },
  },
}

function stateOf(wrapper: any): any {
  return wrapper.vm.$.setupState
}

const plateSources = [
  {
    model: 'FILM',
    copyId: 5,
    copyNo: 'FC-2612-0001',
    filmId: 1,
    filmNo: 'FL-1',
    filmName: '抽屉盒',
    filmVersionId: 12,
    filmVersionNo: 6,
    productId: 1,
    styles: [{ styleId: 11, styleNo: 'ST-11', name: '覆黑', colorNo: 'PANTONE-1', productId: 1 }],
  },
  {
    model: 'FILM',
    copyId: 6,
    copyNo: 'FC-2612-0002',
    impositionId: 3,
    impositionNo: 'IM-1',
    impositionName: '双拼',
    productId: 1,
    styles: [{ styleId: 12, styleNo: 'ST-12', name: '烫金', colorNo: 'PANTONE-2', productId: 1 }],
  },
]

function plateRow(overrides: Record<string, unknown> = {}) {
  return {
    sourceProducts: [{productId:1,productCode:'P-001',productName:'抽屉盒'}],
    sharedProducts: [{productId:2,productCode:'P-002',productName:'共版产品'}],
    sharedStyles: [{styleId:22,styleNo:'ST-22',productId:2,productCode:'P-002',productName:'共版产品'}],
    plateId: 9,
    plateNo: 'PL-2612-0001',
    frameId: 7,
    frameNo: 'F-7',
    stretchId: 33,
    position: '居中',
    status: 'RELEASED',
    sourcesJson: JSON.stringify(plateSources),
    releasedBy: '张三',
    releasedTime: '2026-12-08 12:00:00',
    washedTime: null,
    endReason: null,
    revision: 2,
    createBy: '李四',
    createTime: '2026-12-08 11:00:00',
    usage: {
      state: 'IN_USE',
      production: [{ orderNo: 'WO-301', processName: '印刷', startTime: '2026-12-08 11:30:00' }],
      samples: [],
      anomalies: [],
    },
    ...overrides,
  }
}

const availableCopy = {
  copyId: 5,
  copyNo: 'FC-2612-0001',
  status: 'AVAILABLE',
  filmId: 1,
  filmVersionNo: 6,
  covers: [
    { styleId: 11, styleNo: 'ST-11', name: '覆黑', colorNo: 'PANTONE-1', productId: 1, productCode: 'P-001', productName: '抽屉盒' },
    { styleId: 12, styleNo: 'ST-12', name: '烫金', colorNo: 'PANTONE-2', productId: 1, productCode: 'P-001', productName: '抽屉盒' },
  ],
}

const frameRow = {
  frameId: 7,
  frameNo: 'F-7',
  frameType: '网框',
  revision: 3,
  currentPlate: null,
  currentStretch: { stretchId: 33, mesh: 300, tensionNcm: 20, qualified: true },
}

beforeEach(() => {
  push.mockClear()
  api.listProductPage.mockReset().mockResolvedValue({
    data: { records: [{ productId: 1, productCode: 'P-001', productName: '抽屉盒' }] },
  })
  api.copies.mockReset().mockResolvedValue({ data: { records: [availableCopy], total: 1 } })
  api.plates.mockReset().mockResolvedValue({ data: { records: [plateRow()], total: 1, currentTotal: 1, historyTotal: 0 } })
  api.frames.mockReset().mockResolvedValue({ data: { records: [frameRow], total: 1 } })
  api.createPlate.mockReset().mockResolvedValue({ data: { plateId: 10, plateNo: 'PL-NEW', status: 'PENDING' } })
  api.washPlate.mockReset().mockResolvedValue({ data: { plateId: 9, status: 'WASHED' } })
  api.scrapPlate.mockReset().mockResolvedValue({ data: { plateId: 9, status: 'SCRAPPED' } })
  api.plateImpact.mockReset().mockResolvedValue({
    data: { gaps: [], orderIds: [], unverified: [], impactToken: 'tok', plateRevision: 2 },
  })
  api.plateDetail.mockReset().mockResolvedValue({
    data: {
      ...plateRow(),
      history: [
        { actionLabel: '制版', description: '制版 PL-2612-0001', operateTime: '2026-12-08 11:00:00', afterStatus: 'PENDING' },
        { actionLabel: '检验放行', description: '复检合格', operateTime: '2026-12-08 12:00:00', afterStatus: 'RELEASED' },
      ],
    },
  })
})

describe('网版页接真实后端', () => {
  it('列表显示网版号、多张来源底片、覆盖色版、状态与放行时间', async () => {
    const wrapper = mount(Plates, { global })
    await flushPromises()

    expect(api.plates).toHaveBeenCalledTimes(1)
    const text = wrapper.text()
    expect(text).toContain('PL-2612-0001')
    expect(text).toContain('ST-11')
    expect(text).toContain('P-002')
    expect(text).toContain('FC-2612-0001')
    expect(text).toContain('FC-2612-0002')
    expect(text).toContain('已放行')
    expect(text).toContain('使用中：生产：WO-301 · 印刷')
    expect(text).toContain('2026-12-08 12:00')
    expect(text).not.toContain('2026-12-08 12:00:00')
    expect(text).not.toContain('演示')
    wrapper.unmount()
  })

  it('不再提供晒版表单与常驻提示，制版入口只在网框页', async () => {
    const wrapper = mount(Plates, { global })
    await flushPromises()
    expect(wrapper.text()).not.toContain('从底片晒版')
    expect(wrapper.text()).not.toContain('晒版并记录实际覆盖')
    const state = stateOf(wrapper)
    expect(state.expose).toBeUndefined()
    expect(state.selectedFrameId).toBeUndefined()
    expect(wrapper.text()).toContain('网框与绷网')
    expect(state.activeTab).toBe('plates')
    state.activeTab = 'plates'
    state.openFrameOperations({...plateRow(),frameNo:'F-7'}); expect(state.activeTab).toBe('frame')
    expect(state.focusFrameNo).toBe('F-7')
    wrapper.unmount()
  })

  it('当前/历史切换清掉不适用状态并重置第一页，标题分别标数量', async () => {
    api.plates.mockResolvedValue({ data: { records: [], total: 1, currentTotal: 3, historyTotal: 2 } })
    const wrapper = mount(Plates, { global })
    await flushPromises()
    const state = stateOf(wrapper)
    expect(wrapper.text()).toContain('当前 3 块 / 历史 2 条')
    expect(state.currentStatusOptions.map((item: any) => item.value)).toEqual(['PENDING', 'FAILED', 'RELEASED'])
    expect(state.historyStatusOptions.map((item: any) => item.value)).toEqual(['WASHED', 'SCRAPPED'])

    state.pageNum = 2
    state.statusFilter = 'RELEASED'
    state.plateScope = 'HISTORY'
    await state.changeScope()
    await flushPromises()
    expect(state.pageNum).toBe(1)
    expect(state.statusFilter).toBe('')
    expect(api.plates.mock.calls.at(-1)?.[0]).toMatchObject({ scope: 'HISTORY', pageNum: 1, pageSize: 20 })
    wrapper.unmount()
  })

  it('占用缺失明确说明，读取异常不伪装空闲', async () => {
    api.plates.mockResolvedValueOnce({ data: { records: [plateRow({ usage: null })], total: 1, currentTotal: 1, historyTotal: 0 } })
    let wrapper = mount(Plates, { global })
    await flushPromises()
    expect(wrapper.text()).toContain('占用未记录')
    expect(wrapper.text()).toContain('占用资料未记录')
    wrapper.unmount()

    api.plates.mockResolvedValueOnce({ data: { records: [plateRow({ usage: { state: 'UNKNOWN', production: [], samples: [], anomalies: ['生产占用读取失败'] } })], total: 1, currentTotal: 1, historyTotal: 0 } })
    wrapper = mount(Plates, { global })
    await flushPromises()
    expect(wrapper.text()).toContain('占用未知')
    expect(wrapper.text()).toContain('生产占用读取失败')
    wrapper.unmount()
  })

  it('来源/共版标签过多时折叠，可只读查看全部', async () => {
    const sources = Array.from({ length: 4 }, (_, sourceIndex) => ({
      model: 'FILM',
      copyId: 100 + sourceIndex,
      copyNo: `FC-LONG-${sourceIndex}`,
      filmVersionNo: 6,
      styles: [
        { styleId: 1000 + sourceIndex * 2, styleNo: `ST-A-${sourceIndex}`, name: '正面', productId: 1 },
        { styleId: 1001 + sourceIndex * 2, styleNo: `ST-B-${sourceIndex}`, name: '背面', productId: 1 },
      ],
    }))
    api.plates.mockResolvedValueOnce({ data: {
      records: [plateRow({
        sourcesJson: JSON.stringify(sources),
        sharedStyles: [{ styleId: 22, styleNo: 'ST-22', productId: 2, productCode: 'P-002', productName: '共版产品' }],
      })],
      total: 1,
      currentTotal: 1,
      historyTotal: 0,
    } })
    const wrapper = mount(Plates, { global })
    await flushPromises()
    const state = stateOf(wrapper)
    const row = state.filtered[0]
    expect(state.visibleTags(row)).toHaveLength(6)
    expect(state.hiddenTagCount(row)).toBe(3)
    state.openTagDialog(row)
    expect(state.tagDialogVisible).toBe(true)
    expect(state.tagDialogTags).toHaveLength(9)
    wrapper.unmount()
  })

  it('洗版只提交状态动作，不动来源与放行时间', async () => {
    vi.spyOn(ElMessageBox, 'prompt').mockResolvedValue({ value: '换版洗版' } as any)
    const wrapper = mount(Operations, { global })
    const state = stateOf(wrapper)
    await state.changePlate(plateRow(), 'wash')
    await flushPromises()

    expect(api.washPlate).toHaveBeenCalledTimes(1)
    const [plateId, payload] = api.washPlate.mock.calls[0]
    expect(plateId).toBe(9)
    expect(Object.keys(payload).sort()).toEqual(['expectedRevision', 'impactToken', 'reason', 'requestId'])
    expect(payload).toMatchObject({ reason: '换版洗版', expectedRevision: 2, impactToken: 'tok' })
    expect(api.scrapPlate).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('详情显示全部来源底片、实际覆盖色版、版本与状态记录', async () => {
    const wrapper = mount(Plates, { global })
    await flushPromises()
    const state = stateOf(wrapper)

    await state.openDetail(state.filtered[0])
    await flushPromises()

    expect(api.plateDetail).toHaveBeenCalledWith(9)
    expect(wrapper.findComponent({ name: 'ScreenPlateDetail' }).exists()).toBe(true)
    const text = wrapper.text()
    expect(text).toContain('ST-11')
    expect(text).toContain('FC-2612-0001')
    expect(text).toContain('FC-2612-0002')
    expect(text).toContain('IM-1')
    expect(text).toContain('ST-12')
    expect(text).toContain('V6')
    expect(text).toContain('版本未记录')
    expect(text).toContain('检验放行')
    wrapper.unmount()
  })

  it('待检验网版可放行或判不合格，检验记录必填并带版本号', async () => {
    const wrapper = mount(Operations, { global })
    const state = stateOf(wrapper)
    state.openInspect({ plateId: 9, plateNo: 'PL-9', status: 'PENDING', revision: 2 })
    await state.submitInspect()
    expect(api.releasePlate).not.toHaveBeenCalled()

    state.inspectForm.inspection = ' 对位、线条合格 '
    await state.submitInspect()
    expect(api.releasePlate).toHaveBeenCalledWith(9, expect.objectContaining({ expectedRevision: 2, inspection: '对位、线条合格' }))

    state.openInspect({ plateId: 9, plateNo: 'PL-9', status: 'PENDING', revision: 2 })
    state.inspectForm.passed = false
    state.inspectForm.inspection = '图案缺损'
    await state.submitInspect()
    expect(api.failPlate).toHaveBeenCalledWith(9, expect.objectContaining({ inspection: '图案缺损' }))
    wrapper.unmount()
  })
})
