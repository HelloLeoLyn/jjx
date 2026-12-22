import { flushPromises, mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { ElMessage, ElMessageBox } from 'element-plus'
import Copies from '../copies/index.vue'
import FilmSizeInput from '@/components/FilmSizeInput.vue'
import { FILM_SIZE_REQUIRED_MESSAGE } from '@/components/filmSize'

const push = vi.hoisted(() => vi.fn())
vi.mock('vue-router', () => ({
  useRoute: () => ({ path: '/film-center/copies', query: {} }),
  useRouter: () => ({ push }),
  createRouter: () => ({ push: vi.fn(), replace: vi.fn(), beforeEach: vi.fn(), afterEach: vi.fn(), onError: vi.fn() }),
  createWebHistory: () => ({}),
}))

const api = vi.hoisted(() => ({
  listProductPage: vi.fn(),
  productFilmLedger: vi.fn(),
  copies: vi.fn(),
  plates: vi.fn(),
  copyEngineering: vi.fn(),
  applyIssue: vi.fn(),
  issueCopy: vi.fn(),
  receiveCopy: vi.fn(),
  filmLocationWarehouse: vi.fn(),
  filmLocationLeaves: vi.fn(),
  filmLocationLeaf: vi.fn(),
  versions: vi.fn(),
  versionDetail: vi.fn(),
  frames: vi.fn(),
}))

vi.mock('@/api/product', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/api/product')>()),
  listProductPage: api.listProductPage,
}))
vi.mock('@/api/product/film', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/product/film')>()
  return {
    ...actual,
    filmModelApi: {
      ...actual.filmModelApi,
      productFilmLedger: api.productFilmLedger,
      copies: api.copies,
      plates: api.plates,
      copyEngineering: api.copyEngineering,
      applyIssue: api.applyIssue,
      issueCopy: api.issueCopy,
      receiveCopy: api.receiveCopy,
      filmLocationWarehouse: api.filmLocationWarehouse,
      filmLocationLeaves: api.filmLocationLeaves,
      filmLocationLeaf: api.filmLocationLeaf,
    },
    filmVersionApi: { ...actual.filmVersionApi, versions: api.versions, detail: api.versionDetail },
  }
})
vi.mock('@/api/engineering/resource', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/engineering/resource')>()
  return { ...actual, engineeringResourceApi: { ...actual.engineeringResourceApi, listPrintFrames: api.frames } }
})

const global = {
  stubs: {
    ElDrawer: { props: ['modelValue'], template: '<div v-if="modelValue"><slot /></div>' },
    AppDialog: { props: ['modelValue', 'title'], template: '<section v-if="modelValue"><slot /><slot name="footer" /></section>' },
  },
}

function stateOf(wrapper: any): any {
  return wrapper.vm.$.setupState
}

function cover(styleId: number, styleNo: string, name: string, colorNo: string) {
  return { copyId: 5, styleId, styleNo, name, colorNo, productId: 1, productCode: 'P-001', productName: '抽屉盒' }
}

function copyRow(overrides: Record<string, unknown> = {}) {
  return {
    copyId: 5,
    copyNo: 'FC-2612-0001',
    status: 'AVAILABLE',
    location: 'A-01',
    locationId: 121,
    locationCode: 'FA-R01L01B01',
    locationName: 'A区-01架-01层-01格',
    slotNo: 2,
    filmId: 1,
    filmNo: 'FL-1',
    filmName: '抽屉盒',
    filmVersionId: 12,
    filmVersionNo: 6,
    requestId: 3,
    requestNo: 'BR-1',
    revision: 1,
    createTime: '2026-12-08 10:00:00',
    receivedTime: '2026-12-08 11:00:00',
    covers: [cover(11, 'ST-11', '覆黑', 'PANTONE-1'), cover(12, 'ST-12', '烫金', 'PANTONE-2')],
    ...overrides,
  }
}

const ledger = {
  hasArchive: true,
  product: { productId: 1, productCode: 'P-001', productName: '抽屉盒' },
  filmId: 1,
  filmNo: 'FL-1',
  currentVersion: { versionId: 12, versionNo: 6, status: 'PUBLISHED' },
  styles: [
    { styleId: 11, styleNo: 'ST-11', name: '覆黑', colorNo: 'PANTONE-1', effectiveVersionNo: 6 },
    { styleId: 12, styleNo: 'ST-12', name: '烫金', colorNo: 'PANTONE-2', effectiveVersionNo: 6 },
  ],
  summary: { styleCount: 2, availableCopyCount: 1, availablePlateCount: 0 },
}

beforeEach(() => {
  push.mockClear()
  api.listProductPage.mockReset().mockResolvedValue({
    data: {
      records: [
        { productId: 1, productCode: 'P-001', productName: '抽屉盒' },
        { productId: 2, productCode: 'P-002', productName: '手提袋' },
      ],
    },
  })
  api.productFilmLedger.mockReset().mockResolvedValue({ data: ledger })
  api.copies.mockReset().mockResolvedValue({ data: { records: [copyRow()], total: 1 } })
  api.plates.mockReset().mockResolvedValue({ data: { records: [], total: 0 } })
  api.copyEngineering.mockReset().mockResolvedValue({
    data: {
      copyNo: 'FC-2612-0001',
      filmVersionNo: 6,
      versionSource: 'FILM_VERSION',
      film: { filmNo: 'FL-1', filmName: '抽屉盒' },
      styles: [
        { styleId: 11, styleNo: 'ST-11', name: '覆黑', colorNo: 'PANTONE-1' },
        { styleId: 12, styleNo: 'ST-12', name: '烫金', colorNo: 'PANTONE-2' },
      ],
    },
  })
  api.applyIssue.mockReset().mockResolvedValue({ data: { requestId: 4, requestNo: 'BR-2', copyIds: [6], styleCount: 2 } })
  api.issueCopy.mockReset().mockResolvedValue({ data: { copyId: 5, status: 'ISSUED' } })
  api.receiveCopy.mockReset().mockResolvedValue({ data: { copyId: 5, status: 'AVAILABLE' } })
  api.filmLocationWarehouse.mockReset().mockResolvedValue({ data: 6 })
  api.filmLocationLeaves.mockReset().mockResolvedValue({ data: [] })
  api.filmLocationLeaf.mockReset().mockResolvedValue({ data: {} })
  api.versions.mockReset().mockResolvedValue({
    data: { records: [{ versionId: 12, versionNo: 6, status: 'PUBLISHED', revision: 0 }] },
  })
  api.versionDetail.mockReset().mockResolvedValue({
    data: {
      content: {
        sourceFilm: { filmId: 1 },
        styles: [
          { styleId: 11, styleNo: 'ST-11', name: '覆黑', colorNo: 'PANTONE-1' },
          { styleId: 12, styleNo: 'ST-12', name: '烫金', colorNo: 'PANTONE-2' },
        ],
      },
    },
  })
  api.frames.mockReset().mockResolvedValue({ data: { records: [], total: 0 } })
})

describe('底片页接真实后端', () => {
  it('列表读取真实接口，显示覆盖色版、来源版本与状态', async () => {
    const wrapper = mount(Copies, { global })
    await flushPromises()

    expect(api.copies).toHaveBeenCalledTimes(1)
    const text = wrapper.text()
    expect(text).toContain('FC-2612-0001')
    expect(text).toContain('ST-11')
    expect(text).toContain('V6')
    expect(text).toContain('BR-1')
    expect(text).toContain('可用')
    expect(text).toContain('FA-R01L01B01 · A区-01架-01层-01格-2')
    expect(stateOf(wrapper).copyLocationLabel({
      locationId: 121,
      locationCode: 'FA-R01L01B01',
      locationName: 'A区-01架-01层-01格',
      slotNo: null,
      location: null,
    })).toBe('FA-R01L01B01 · A区-01架-01层-01格')
    expect(text).not.toContain('演示')
    wrapper.unmount()
  })

  it('产品筛选提交后端筛选条件并采用分页结果', async () => {
    const wrapper = mount(Copies, { global })
    await flushPromises()
    const state = stateOf(wrapper)
    expect(state.filtered).toHaveLength(1)

    state.productFilter = 2
    api.copies.mockResolvedValueOnce({ data: { records: [], total: 0 } })
    await state.searchCopies()
    await flushPromises()
    expect(api.copies).toHaveBeenLastCalledWith(expect.objectContaining({ productId: 2, pageNum: 1, pageSize: 20 }))
    expect(state.filtered).toHaveLength(0)

    state.productFilter = 1
    await state.searchCopies()
    await flushPromises()
    expect(state.filtered).toHaveLength(1)
    wrapper.unmount()
  })

  it('待出片只给「出片」，登记出片走真实接口并转待回片', async () => {
    api.copies.mockResolvedValue({ data: { records: [copyRow({ status: 'REQUESTED', receivedTime: null })], total: 1 } })
    const confirm = vi.spyOn(ElMessageBox, 'confirm').mockResolvedValue('confirm' as never)
    const wrapper = mount(Copies, { global })
    await flushPromises()
    const state = stateOf(wrapper)

    expect(wrapper.text()).toContain('待出片')
    expect(wrapper.text()).toContain('出片')
    expect(state.receiveVisible).toBe(false)
    expect(wrapper.text()).not.toContain('拆片')

    await state.issueCopy(state.copies[0])
    await flushPromises()
    expect(api.issueCopy).toHaveBeenCalledTimes(1)
    const [copyId, payload] = api.issueCopy.mock.calls[0]
    expect(copyId).toBe(5)
    expect(payload.expectedRevision).toBe(1)
    expect(payload.operationId).toBeTruthy()
    confirm.mockRestore()
    wrapper.unmount()
  })

  it('待回片弹框录片号/尺寸/材质/厚度/位置，尺寸必填且提交规范宽*高', async () => {
    api.copies.mockResolvedValue({ data: { records: [copyRow({ status: 'ISSUED', receivedTime: null })], total: 1 } })
    const wrapper = mount(Copies, { global })
    await flushPromises()
    const state = stateOf(wrapper)

    expect(wrapper.text()).toContain('待回片')
    expect(wrapper.text()).not.toContain('拆片')

    state.openReceive(state.copies[0])
    await flushPromises()
    expect(state.receiveVisible).toBe(true)
    expect(state.receiveTarget.copyNo).toBe('FC-2612-0001')
    expect(wrapper.text()).toContain('回片登记')
    expect(wrapper.text()).toContain('厚度(mm)')

    const warning = vi.spyOn(ElMessage, 'warning').mockImplementation((() => undefined) as any)
    await state.submitReceive()
    await flushPromises()
    expect(api.receiveCopy).not.toHaveBeenCalled()
    expect(warning).toHaveBeenCalledWith(FILM_SIZE_REQUIRED_MESSAGE)
    expect(state.receiveVisible).toBe(true)

    wrapper.findComponent(FilmSizeInput).vm.$emit('update:modelValue', '300*400')
    await nextTick()
    expect(state.receiveForm.size).toBe('300*400')
    state.receiveForm.material = 'PET'
    state.receiveForm.thicknessMm = 0.125
    state.receiveForm.locationId = '121'
    state.receiveForm.slotNo = 2
    await state.submitReceive()
    await flushPromises()
    expect(api.receiveCopy).toHaveBeenCalledTimes(1)
    const [copyId, payload] = api.receiveCopy.mock.calls[0]
    expect(copyId).toBe(5)
    expect(payload).toMatchObject({
      copyNo: 'FC-2612-0001',
      size: '300*400',
      material: 'PET',
      thicknessMm: 0.125,
      locationId: 121,
      slotNo: 2,
      expectedRevision: 1,
    })
    expect(payload.location).toBeUndefined()
    warning.mockRestore()
    wrapper.unmount()
  })

  it('回片位置必填：填了尺寸但未选 WH-FLM 库位时不提交', async () => {
    api.copies.mockResolvedValue({ data: { records: [copyRow({ status: 'ISSUED', receivedTime: null })], total: 1 } })
    const wrapper = mount(Copies, { global })
    await flushPromises()
    const state = stateOf(wrapper)
    state.openReceive(state.copies[0])
    state.receiveForm.size = '300*400'
    await flushPromises()
    const warning = vi.spyOn(ElMessage, 'warning').mockImplementation((() => undefined) as any)
    await state.submitReceive()
    await flushPromises()
    expect(api.receiveCopy).not.toHaveBeenCalled()
    expect(warning).toHaveBeenCalledWith('请选择菲林仓（WH-FLM）的末级库位')
    expect(state.receiveVisible).toBe(true)
    warning.mockRestore()
    wrapper.unmount()
  })

  it('详情显示覆盖色版与来源版本，可用片才给拆片与详情', async () => {
    const wrapper = mount(Copies, { global })
    await flushPromises()
    const state = stateOf(wrapper)

    expect(wrapper.text()).toContain('可用')
    expect(wrapper.text()).toContain('拆片')
    expect(wrapper.text()).toContain('详情')

    await state.openDetail(state.copies[0])
    await flushPromises()
    expect(state.detailCovers).toHaveLength(2)
    expect(state.detailCovers.map((row: any) => row.styleNo)).toEqual(['ST-11', 'ST-12'])
    expect(state.detailVersionLabel).toBe('V6')
    expect(wrapper.text()).toContain('FA-R01L01B01 · A区-01架-01层-01格-2')
    wrapper.unmount()
  })

  it('详情列出用该片晒出的真实网版', async () => {
    const sourcesJson = JSON.stringify([
      {
        model: 'FILM',
        copyId: 5,
        copyNo: 'FC-2612-0001',
        filmId: 1,
        filmNo: 'FL-1',
        filmVersionId: 12,
        filmVersionNo: 6,
        productId: 1,
        styles: [{ styleId: 11, styleNo: 'ST-11', name: '覆黑', colorNo: 'PANTONE-1', productId: 1 }],
      },
    ])
    api.plates.mockResolvedValue({
      data: { records: [{ plateId: 9, plateNo: 'PL-2612-0001', frameId: 7, status: 'PENDING', sourcesJson, revision: 1 }], total: 1 },
    })
    const wrapper = mount(Copies, { global })
    await flushPromises()
    const state = stateOf(wrapper)
    await state.openDetail(state.copies[0])
    await flushPromises()

    expect(state.copyPlates).toHaveLength(1)
    expect(state.copyPlates[0].plateNo).toBe('PL-2612-0001')
    expect(state.copyPlates[0].coveredStyleLabels).toEqual(['ST-11'])
    wrapper.unmount()
  })
})
