import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import Copies from '../copies/index.vue'

const push = vi.hoisted(() => vi.fn())
vi.mock('vue-router', () => ({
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
  issueVersion: vi.fn(),
  receive: vi.fn(),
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
      issueVersion: api.issueVersion,
      receive: api.receive,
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
  api.issueVersion.mockReset().mockResolvedValue({ data: { copyIds: [5], requestNo: 'BR-2' } })
  api.receive.mockReset().mockResolvedValue({ data: { status: 'DONE' } })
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
    expect(text).not.toContain('演示')
    wrapper.unmount()
  })

  it('产品筛选按覆盖色版所属产品过滤真实列表', async () => {
    const wrapper = mount(Copies, { global })
    await flushPromises()
    const state = stateOf(wrapper)
    expect(state.filtered).toHaveLength(1)

    state.productFilter = 2
    await flushPromises()
    expect(state.filtered).toHaveLength(0)

    state.productFilter = 1
    await flushPromises()
    expect(state.filtered).toHaveLength(1)
    wrapper.unmount()
  })

  it('按版本出片只提交实际勾选的色版，版本与档案来自真实版本详情', async () => {
    const wrapper = mount(Copies, { global })
    await flushPromises()
    const state = stateOf(wrapper)

    await state.openIssue()
    await flushPromises()
    expect(state.issueVersions).toHaveLength(1)
    expect(state.issueVersions[0].versionNo).toBe(6)
    expect(state.issueVersionId).toBe(12)
    expect(state.issueFilmId).toBe(1)
    expect(state.issueSelectedStyles).toEqual([11, 12])

    state.issueSelectedStyles = [12]
    state.issueQuantity = 2
    await state.submitIssue()
    await flushPromises()

    expect(api.issueVersion).toHaveBeenCalledTimes(1)
    const [filmId, versionId, payload] = api.issueVersion.mock.calls[0]
    expect(filmId).toBe(1)
    expect(versionId).toBe(12)
    expect(payload).toMatchObject({ quantity: 2, styleIds: [12] })
    expect(payload.operationId).toBeTruthy()
    wrapper.unmount()
  })

  it('详情显示覆盖色版与来源版本；申请中的片确认回片调用真实接口', async () => {
    api.copies.mockResolvedValue({ data: { records: [copyRow({ status: 'REQUESTED', receivedTime: null })], total: 1 } })
    const wrapper = mount(Copies, { global })
    await flushPromises()
    const state = stateOf(wrapper)

    await state.openDetail(state.copies[0])
    await flushPromises()
    expect(state.detailCovers).toHaveLength(2)
    expect(state.detailCovers.map((row: any) => row.styleNo)).toEqual(['ST-11', 'ST-12'])
    expect(state.detailVersionLabel).toBe('V6')

    await state.receiveCopy()
    await flushPromises()
    expect(api.receive).toHaveBeenCalledTimes(1)
    const [filmId, requestId, payload] = api.receive.mock.calls[0]
    expect(filmId).toBe(1)
    expect(requestId).toBe(3)
    expect(payload.copies).toEqual([{ copyId: 5, expectedRevision: 1 }])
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
