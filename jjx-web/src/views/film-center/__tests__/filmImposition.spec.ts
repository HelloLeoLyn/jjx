import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import Copies from '../copies/index.vue'
import Trace from '../trace/index.vue'

vi.mock('vue-router', () => ({
  useRouter: () => ({ push: vi.fn() }),
  createRouter: () => ({ push: vi.fn(), replace: vi.fn(), beforeEach: vi.fn(), afterEach: vi.fn(), onError: vi.fn() }),
  createWebHistory: () => ({}),
}))

const api = vi.hoisted(() => ({
  listProductPage: vi.fn(),
  productFilmLedger: vi.fn(),
  copies: vi.fn(),
  plates: vi.fn(),
  copyEngineering: vi.fn(),
  bindCopyDesign: vi.fn(),
  issueVersion: vi.fn(),
  issueImposition: vi.fn(),
  impositions: vi.fn(),
  impositionDetail: vi.fn(),
  versions: vi.fn(),
  versionDetail: vi.fn(),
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
      bindCopyDesign: api.bindCopyDesign,
      issueVersion: api.issueVersion,
      issueImposition: api.issueImposition,
      impositions: api.impositions,
      impositionDetail: api.impositionDetail,
    },
    filmVersionApi: { ...actual.filmVersionApi, versions: api.versions, detail: api.versionDetail },
  }
})

const global = {
  stubs: {
    ElDrawer: { props: ['modelValue'], template: '<div v-if="modelValue"><slot /></div>' },
    AppDialog: { props: ['modelValue', 'title'], template: '<section v-if="modelValue"><slot /><slot name="footer" /></section>' },
    ElTree: { props: ['data'], template: '<div class="trace-tree-stub">{{ JSON.stringify(data) }}</div>' },
  },
}

function stateOf(wrapper: any): any {
  return wrapper.vm.$.setupState
}

/** 拼版行：YL-001 三个色版行 + YL-002 四个色版行中的两行；出片时各按自己的版本冻结。 */
const impositionLines = [
  { lineId: 1, styleId: 11, styleNo: 'ST-11', name: '覆黑', colorNo: 'PANTONE-1', versionNo: 2, x: 0, y: 0, rotation: 0, sortNo: 1, productId: 1, productCode: 'YL-001-MEOO', productName: '抽屉盒' },
  { lineId: 2, styleId: 12, styleNo: 'ST-12', name: '烫金', colorNo: 'PANTONE-2', versionNo: 2, x: 80, y: 0, rotation: 0, sortNo: 2, productId: 1, productCode: 'YL-001-MEOO', productName: '抽屉盒' },
  { lineId: 3, styleId: 13, styleNo: 'ST-13', name: '专色', colorNo: 'PANTONE-3', versionNo: 1, x: 160, y: 0, rotation: 0, sortNo: 3, productId: 1, productCode: 'YL-001-MEOO', productName: '抽屉盒' },
  { lineId: 4, styleId: 21, styleNo: 'ST-21', name: '覆膜', colorNo: 'PANTONE-4', versionNo: 3, x: 0, y: 120, rotation: 0, sortNo: 4, productId: 2, productCode: 'YL-002-MEOO', productName: '手提袋' },
  { lineId: 5, styleId: 22, styleNo: 'ST-22', name: 'UV', colorNo: 'PANTONE-5', versionNo: 3, x: 80, y: 120, rotation: 90, sortNo: 5, productId: 2, productCode: 'YL-002-MEOO', productName: '手提袋' },
]

const impositionRow = {
  impositionId: 7,
  impositionNo: 'IM-2612-0001',
  name: '双产品拼版',
  status: 'ACTIVE',
  revision: 0,
  lineCount: 5,
  productCount: 2,
  productLabels: 'YL-001-MEOO 抽屉盒 / YL-002-MEOO 手提袋',
  designFileId: 501,
  designStatus: 'OK',
}

function cover(styleId: number, styleNo: string, productId: number, productCode: string, productName: string) {
  return { copyId: 9, styleId, styleNo, name: styleNo, colorNo: 'PANTONE', productId, productCode, productName }
}

/** 拼版片：filmId 为空，来源是拼版号；覆盖两个产品的色版行。 */
function impositionCopyRow(overrides: Record<string, unknown> = {}) {
  return {
    copyId: 9,
    copyNo: 'FC-2612-0009',
    status: 'AVAILABLE',
    filmId: null,
    filmNo: null,
    filmName: null,
    filmVersionId: null,
    filmVersionNo: null,
    impositionId: 7,
    impositionNo: 'IM-2612-0001',
    impositionName: '双产品拼版',
    designFileId: 501,
    requestId: null,
    requestNo: null,
    revision: 0,
    createTime: '2026-12-08 22:00:00',
    receivedTime: null,
    covers: [
      cover(11, 'ST-11', 1, 'YL-001-MEOO', '抽屉盒'),
      cover(12, 'ST-12', 1, 'YL-001-MEOO', '抽屉盒'),
      cover(21, 'ST-21', 2, 'YL-002-MEOO', '手提袋'),
      cover(22, 'ST-22', 2, 'YL-002-MEOO', '手提袋'),
    ],
    ...overrides,
  }
}

/** 单产品片：filmId/filmNo 正常，来源不是拼版。 */
function singleCopyRow(overrides: Record<string, unknown> = {}) {
  return {
    copyId: 10,
    copyNo: 'FC-2612-0010',
    status: 'AVAILABLE',
    filmId: 1,
    filmNo: 'FL-1',
    filmName: '抽屉盒档案',
    filmVersionId: 12,
    filmVersionNo: 6,
    impositionId: null,
    impositionNo: null,
    impositionName: null,
    designFileId: null,
    requestId: null,
    requestNo: null,
    parentCopyId: null,
    revision: 0,
    createTime: '2026-12-08 22:00:00',
    receivedTime: null,
    covers: [cover(11, 'ST-11', 1, 'YL-001-MEOO', '抽屉盒')],
    ...overrides,
  }
}

const ledger = {
  hasArchive: true,
  product: { productId: 1, productCode: 'YL-001-MEOO', productName: '抽屉盒' },
  filmId: 1,
  filmNo: 'FL-1',
  currentVersion: { versionId: 12, versionNo: 6, status: 'PUBLISHED' },
  styles: [{ styleId: 11, styleNo: 'ST-11', name: '覆黑', colorNo: 'PANTONE-1' }],
}

beforeEach(() => {
  api.listProductPage.mockReset().mockResolvedValue({
    data: {
      records: [
        { productId: 1, productCode: 'YL-001-MEOO', productName: '抽屉盒' },
        { productId: 2, productCode: 'YL-002-MEOO', productName: '手提袋' },
      ],
    },
  })
  api.productFilmLedger.mockReset().mockResolvedValue({ data: ledger })
  // 按拼版取片返回拼版片；按档案取片（追溯页单产品链）不返回拼版片，避免把拼版片混进版本分组。
  api.copies.mockReset().mockImplementation((params: any) => {
    if (params?.filmId) return Promise.resolve({ data: { records: [], total: 0 } })
    return Promise.resolve({ data: { records: [impositionCopyRow()], total: 1 } })
  })
  api.plates.mockReset().mockResolvedValue({ data: { records: [], total: 0 } })
  api.copyEngineering.mockReset().mockResolvedValue({
    data: {
      copyNo: 'FC-2612-0009',
      filmId: null,
      status: 'AVAILABLE',
      revision: 0,
      designFileId: 501,
      filmVersionNo: null,
      versionSource: 'FILM_IMPOSITION',
      impositionId: 7,
      impositionNo: 'IM-2612-0001',
      impositionName: '双产品拼版',
      productCount: 2,
      film: null,
      styles: impositionLines.map((line) => ({
        styleId: line.styleId,
        styleNo: line.styleNo,
        name: line.name,
        colorNo: line.colorNo,
        versionNo: line.versionNo,
        versionSource: 'FILM_IMPOSITION',
      })),
    },
  })
  api.bindCopyDesign.mockReset().mockResolvedValue({ data: { copyId: 10 } })
  api.issueVersion.mockReset().mockResolvedValue({ data: { copyIds: [9] } })
  api.issueImposition.mockReset().mockResolvedValue({
    data: { impositionNo: 'IM-2612-0001', copyIds: [9], styleCount: 5, productCount: 2 },
  })
  api.impositions.mockReset().mockResolvedValue({ data: { records: [impositionRow], total: 1 } })
  api.impositionDetail.mockReset().mockResolvedValue({
    data: {
      ...impositionRow,
      designFileId: 501,
      designStatus: 'OK',
      designName: '拼版图.png',
      designWidth: 1200,
      designHeight: 800,
      lines: impositionLines,
    },
  })
  api.versions.mockReset().mockResolvedValue({ data: { records: [{ versionId: 12, versionNo: 6, status: 'PUBLISHED' }] } })
  api.versionDetail.mockReset().mockResolvedValue({
    data: { content: { sourceFilm: { filmId: 1 }, styles: [{ styleId: 11, styleNo: 'ST-11', name: '覆黑', colorNo: 'PANTONE-1' }] } },
  })
})

describe('底片页按拼版出片', () => {
  it('拼版候选只取启用拼版，选择后展示跨产品覆盖行与各自版本', async () => {
    const wrapper = mount(Copies, { global })
    await flushPromises()
    const state = stateOf(wrapper)

    await state.openIssue()
    await flushPromises()
    expect(api.impositions).toHaveBeenCalledWith(expect.objectContaining({ status: 'ACTIVE' }))
    expect(state.impositions).toHaveLength(1)
    expect(state.issueMode).toBe('version')

    state.issueMode = 'imposition'
    state.issueImpositionId = 7
    await state.onIssueImpositionChange()
    await flushPromises()

    expect(api.impositionDetail).toHaveBeenCalledWith(7)
    expect(state.issueImpositionLines).toHaveLength(5)
    expect(state.issueImposition.productCount).toBe(2)
    expect(state.issueImpositionLines.map((line: any) => line.versionNo)).toEqual([2, 2, 1, 3, 3])
    wrapper.unmount()
  })

  it('按拼版出片提交拼版ID、张数与请求编号，不传单产品样式', async () => {
    const wrapper = mount(Copies, { global })
    await flushPromises()
    const state = stateOf(wrapper)

    state.issueMode = 'imposition'
    state.issueImpositionId = 7
    await state.onIssueImpositionChange()
    state.issueQuantity = 2
    await state.submitImpositionIssue()
    await flushPromises()

    expect(api.issueImposition).toHaveBeenCalledTimes(1)
    const [impositionId, payload] = api.issueImposition.mock.calls[0]
    expect(impositionId).toBe(7)
    expect(payload).toMatchObject({ quantity: 2, force: false })
    expect(payload.operationId).toBeTruthy()
    expect(payload.styleIds).toBeUndefined()
    expect(api.issueVersion).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('拼版无图时禁用出片并明确提示先上传', async () => {
    api.impositionDetail.mockResolvedValue({
      data: { ...impositionRow, designFileId: null, designStatus: 'NONE', lines: impositionLines },
    })
    const wrapper = mount(Copies, { global })
    await flushPromises()
    const state = stateOf(wrapper)

    await state.openIssue()
    await flushPromises()
    state.issueMode = 'imposition'
    state.issueImpositionId = 7
    await state.onIssueImpositionChange()
    await flushPromises()

    expect(state.issueImpositionDesignStatus).toBe('NONE')
    expect(state.issueImpositionCanIssue).toBe(false)
    expect(wrapper.text()).toContain('该拼版还没有拼版图')
    await state.submitImpositionIssue()
    await flushPromises()
    expect(api.issueImposition).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('版式指纹不一致（待更新）时禁用出片并提示重传', async () => {
    api.impositionDetail.mockResolvedValue({
      data: { ...impositionRow, designFileId: 501, designStatus: 'STALE', lines: impositionLines },
    })
    const wrapper = mount(Copies, { global })
    await flushPromises()
    const state = stateOf(wrapper)

    await state.openIssue()
    await flushPromises()
    state.issueMode = 'imposition'
    state.issueImpositionId = 7
    await state.onIssueImpositionChange()
    await flushPromises()

    expect(state.issueImpositionDesignStatus).toBe('STALE')
    expect(state.issueImpositionCanIssue).toBe(false)
    expect(wrapper.text()).toContain('待更新')
    await state.submitImpositionIssue()
    await flushPromises()
    expect(api.issueImposition).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('列表与详情显示拼版号、两个产品与逐行版本快照', async () => {
    const wrapper = mount(Copies, { global })
    await flushPromises()
    const state = stateOf(wrapper)

    const text = wrapper.text()
    expect(text).toContain('IM-2612-0001')
    expect(text).toContain('YL-001-MEOO')
    expect(text).toContain('YL-002-MEOO')
    expect(text).toContain('拼版')
    expect(state.copies[0].filmId).toBeNull()

    await state.openDetail(state.copies[0])
    await flushPromises()
    expect(state.detailImpositionLabel).toContain('IM-2612-0001')
    expect(state.detailVersionLabel).toBe('拼版（各行自带版本）')
    expect(state.detailFilmLabel).toBe('IM-2612-0001 双产品拼版')
    expect(state.detailSourceLabel).toBe('拼版')
    expect(state.detailCovers.map((row: any) => row.versionLabel)).toEqual(['V2', 'V2', 'V1', 'V3', 'V3'])
    wrapper.unmount()
  })

  it('单产品片档案列显示档案号与名称，来源仍为档案', async () => {
    api.copies.mockResolvedValue({ data: { records: [singleCopyRow()], total: 1 } })
    api.copyEngineering.mockResolvedValue({
      data: {
        copyNo: 'FC-2612-0010',
        filmId: 1,
        status: 'AVAILABLE',
        revision: 0,
        designFileId: null,
        filmVersionId: 12,
        filmVersionNo: 6,
        versionSource: 'FILM_VERSION',
        film: { filmNo: 'FL-1', filmName: '抽屉盒档案' },
        styles: [{ styleId: 11, styleNo: 'ST-11', name: '覆黑', colorNo: 'PANTONE-1' }],
      },
    })
    const wrapper = mount(Copies, { global })
    await flushPromises()
    const state = stateOf(wrapper)

    expect(wrapper.text()).toContain('FL-1')
    expect(wrapper.text()).toContain('抽屉盒档案')
    await state.openDetail(state.copies[0])
    await flushPromises()
    expect(state.detailFilmLabel).toBe('FL-1 抽屉盒档案')
    expect(state.detailSourceLabel).toBe('档案')
    expect(state.detailImpositionLabel).toBe('')
    wrapper.unmount()
  })

  it('拆片子片可更换子片图，提交旧/新图与原因', async () => {
    api.copies.mockResolvedValue({
      data: {
        records: [singleCopyRow({ copyId: 11, copyNo: 'FC-2612-0011', parentCopyId: 9, designFileId: 501 })],
        total: 1,
      },
    })
    api.copyEngineering.mockResolvedValue({
      data: {
        copyNo: 'FC-2612-0011',
        filmId: 1,
        status: 'AVAILABLE',
        revision: 2,
        designFileId: 501,
        filmVersionId: 12,
        filmVersionNo: 6,
        versionSource: 'FILM_VERSION',
        film: { filmNo: 'FL-1', filmName: '抽屉盒档案' },
        styles: [{ styleId: 11, styleNo: 'ST-11', name: '覆黑', colorNo: 'PANTONE-1' }],
      },
    })
    const wrapper = mount(Copies, { global })
    await flushPromises()
    const state = stateOf(wrapper)
    await state.openDetail(state.copies[0])
    await flushPromises()

    expect(state.activeCopy.parentCopyId).toBe(9)
    expect(state.hasCopyDesign).toBe(true)
    state.copyDesignReason = '客户换图'
    await state.onCopyDesignUploaded(555)
    await flushPromises()

    expect(api.bindCopyDesign).toHaveBeenCalledWith(11, {
      attachmentId: 555,
      expectedRevision: 2,
      reason: '客户换图',
    })
    wrapper.unmount()
  })

  it('拼版片列表提供拆片入口，打开实物拆片弹窗', async () => {
    const wrapper = mount(Copies, { global })
    await flushPromises()
    const state = stateOf(wrapper)

    expect(state.canSplit(state.copies[0])).toBe(true)
    state.openSplit(state.copies[0])
    await flushPromises()
    expect(state.splitVisible).toBe(true)
    expect(state.splitCopy.filmId).toBeNull()
    expect(state.splitCopy.impositionNo).toBe('IM-2612-0001')
    wrapper.unmount()
  })

  it('已晒网版带出拼版号（sourcesJson 携带 impositionNo），单产品片不受影响', async () => {
    const sourcesJson = JSON.stringify([
      {
        model: 'FILM',
        sourceModel: 'FILM_IMPOSITION',
        copyId: 9,
        copyNo: 'FC-2612-0009',
        impositionId: 7,
        impositionNo: 'IM-2612-0001',
        styles: [
          { styleId: 11, styleNo: 'ST-11', name: '覆黑', colorNo: 'PANTONE-1', productId: 1 },
          { styleId: 21, styleNo: 'ST-21', name: '覆膜', colorNo: 'PANTONE-4', productId: 2 },
        ],
      },
    ])
    api.plates.mockResolvedValue({
      data: { records: [{ plateId: 31, plateNo: 'PL-2612-0031', frameId: 7, status: 'PENDING', sourcesJson, revision: 0 }], total: 1 },
    })
    const wrapper = mount(Copies, { global })
    await flushPromises()
    const state = stateOf(wrapper)

    await state.openDetail(state.copies[0])
    await flushPromises()
    expect(state.copyPlates).toHaveLength(1)
    expect(state.copyPlates[0].impositionNos).toEqual(['IM-2612-0001'])
    expect(state.copyPlates[0].coveredStyleLabels).toEqual(['ST-11', 'ST-21'])
    wrapper.unmount()
  })
})

describe('整链追溯带出拼版节点', () => {
  it('按覆盖产品取拼版与拼版底片，拼版片按拼版节点展示', async () => {
    const wrapper = mount(Trace, { global })
    await flushPromises()
    const state = stateOf(wrapper)

    expect(api.impositions).toHaveBeenCalledWith(expect.objectContaining({ productId: 1 }))
    expect(state.impositions).toHaveLength(1)
    expect(state.impositionCopies).toHaveLength(1)

    const root = state.tree[0]
    const impositionNode = root.children.find((node: any) => node.kind === 'imposition')
    expect(impositionNode).toBeTruthy()
    expect(impositionNode.label).toContain('IM-2612-0001')
    expect(impositionNode.children).toHaveLength(1)
    expect(impositionNode.children[0].detail.map((item: any) => item.value).join(' ')).toContain('ST-11 V2')
    wrapper.unmount()
  })
})
