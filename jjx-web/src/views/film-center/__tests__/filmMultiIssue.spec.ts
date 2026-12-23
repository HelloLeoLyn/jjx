import { flushPromises, mount } from '@vue/test-utils'
import { readFileSync } from 'node:fs'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { ElMessage } from 'element-plus'
import Copies from '../copies/index.vue'
import { filmCenterStore, resetFilmDemoData } from '../mock'

vi.mock('vue-router', () => ({
  useRoute: () => ({ path: '/film-center/copies', query: {} }),
  useRouter: () => ({ push: vi.fn(), replace: vi.fn() }),
  createRouter: () => ({
    push: vi.fn(),
    replace: vi.fn(),
    beforeEach: vi.fn(),
    afterEach: vi.fn(),
    onError: vi.fn(),
  }),
  createWebHistory: () => ({}),
}))

const api = vi.hoisted(() => ({
  listProductPage: vi.fn(),
  issueProductSpecs: vi.fn(),
  productFilmLedger: vi.fn(),
  applyIssue: vi.fn(),
  copies: vi.fn(),
  plates: vi.fn(),
  copyEngineering: vi.fn(),
  styleResources: vi.fn(),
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
      issueProductSpecs: api.issueProductSpecs,
      productFilmLedger: api.productFilmLedger,
      applyIssue: api.applyIssue,
      copies: api.copies,
      plates: api.plates,
      copyEngineering: api.copyEngineering,
      styleResources: api.styleResources,
    },
  }
})

const global = {
  stubs: {
    ElDrawer: { props: ['modelValue'], template: '<div v-if="modelValue"><slot /></div>' },
    AppDialog: {
      props: ['modelValue', 'title'],
      template: '<section v-if="modelValue"><slot /><slot name="footer" /></section>',
    },
  },
}

const allSpecs = [
  { productId: 1, productCode: 'P-1', productName: '抽屉盒', machineModel: 'M-1', hasArchive: true, currentVersionId: 10, currentVersionNo: 1, styleCount: 2, availableCopyCount: 0, hasAvailableCopy: false, coveredStyleCount: 0, issueState: 'NONE' },
  { productId: 2, productCode: 'P-2', productName: '手提袋', machineModel: 'M-2', hasArchive: true, currentVersionId: 20, currentVersionNo: 1, styleCount: 5, availableCopyCount: 1, hasAvailableCopy: true, coveredStyleCount: 1, issueState: 'PARTIAL' },
  { productId: 3, productCode: 'P-3', productName: '礼盒', machineModel: 'M-3', hasArchive: true, currentVersionId: 30, currentVersionNo: 2, styleCount: 1, availableCopyCount: 1, hasAvailableCopy: true, coveredStyleCount: 1, issueState: 'READY' },
  { productId: 4, productCode: 'P-4', productName: '标签', machineModel: 'M-4', hasArchive: true, currentVersionId: 40, currentVersionNo: 1, styleCount: 1, availableCopyCount: 0, hasAvailableCopy: false, coveredStyleCount: 0, issueState: 'NONE' },
  { productId: 5, productCode: 'P-5', productName: '纸卡', machineModel: 'M-5', hasArchive: true, currentVersionId: 50, currentVersionNo: 1, styleCount: 1, availableCopyCount: 0, hasAvailableCopy: false, coveredStyleCount: 0, issueState: 'NONE' },
  { productId: 6, productCode: 'P-6', productName: '说明书', machineModel: 'M-6', hasArchive: true, currentVersionId: 60, currentVersionNo: 1, styleCount: 2, availableCopyCount: 0, hasAvailableCopy: false, coveredStyleCount: 0, issueState: 'NONE' },
]

function styleRow(styleId: number, overrides: Record<string, any> = {}) {
  return {
    styleId,
    styleNo: `ST-${styleId}`,
    name: `色版${styleId}`,
    colorNo: `90${styleId}`,
    status: 'ACTIVE',
    effectiveVersionId: styleId * 10,
    effectiveVersionNo: 1,
    copySummary: { availableCopyCount: 0, directCopyCount: 0, sharedCopyCount: 0, pendingIssueCount: 0, pendingReceiveCount: 0, availability: 'MISSING' },
    ...overrides,
  }
}

function ledgerFor(productId: number, rows: any[]) {
  const spec = allSpecs.find((row) => row.productId === productId)!
  return {
    product: { productId, productCode: spec.productCode, productName: spec.productName },
    hasArchive: true,
    currentVersion: { versionId: spec.currentVersionId, versionNo: spec.currentVersionNo, status: 'PUBLISHED' },
    styles: rows,
  }
}

function ledgerRows(productId: number) {
  if (productId === 1)
    return [
      styleRow(11, { coPlateGroupId: 900, coPlateLabel: 'ST-11、ST-31', copySummary: { availableCopyCount: 1, directCopyCount: 0, sharedCopyCount: 1, pendingIssueCount: 0, pendingReceiveCount: 0, availability: 'SHARED' } }),
      styleRow(12),
      styleRow(13, { status: 'DISABLED' }),
    ]
  if (productId === 6) return [styleRow(61), styleRow(62)]
  return [styleRow(productId * 10 + 1)]
}

beforeEach(() => {
  vi.clearAllMocks()
  resetFilmDemoData()
  filmCenterStore.ui.focusProductId = 0
  filmCenterStore.ui.pendingIssueStyleId = ''
  api.listProductPage.mockResolvedValue({
    data: {
      records: allSpecs.map((row) => ({
        productId: row.productId,
        productCode: row.productCode,
        productName: row.productName,
      })),
    },
  })
  api.copies.mockResolvedValue({ data: { records: [], total: 0 } })
  api.plates.mockResolvedValue({ data: { records: [] } })
  api.styleResources.mockResolvedValue({ data: { records: [], total: 0, availableCount: 0, pageNum: 1, pageSize: 10 } })
  api.issueProductSpecs.mockImplementation(async (params: any) => {
    const keyword = String(params.keyword || '')
    const issueState = String(params.issueState || 'ALL')
    const filtered = allSpecs.filter(
      (row) =>
        (!keyword ||
          row.productCode.includes(keyword) ||
          row.machineModel.includes(keyword)) &&
        (issueState !== 'MISSING' || ['NONE', 'PARTIAL'].includes(row.issueState))
    )
    const page = Number(params.pageNum || 1)
    const size = Number(params.pageSize || 5)
    return {
      data: {
        records: filtered.slice((page - 1) * size, page * size),
        total: filtered.length,
        pageNum: page,
        pageSize: size,
      },
    }
  })
  api.productFilmLedger.mockImplementation(async (productId: number) => ({
    data: ledgerFor(productId, ledgerRows(productId)),
  }))
  api.applyIssue.mockResolvedValue({
    data: { requestId: 7, requestNo: 'BR-1', copyIds: [99], styleCount: 2 },
  })
})

async function page() {
  const wrapper = mount(Copies as never, { global })
  await flushPromises()
  const state = (wrapper.vm as any).$.setupState
  return { wrapper, state }
}

describe('出片申请三段式布局（dev-20261222-013）', () => {
  it('区域一按每页5条分页，支持产品编码/机种号搜索与缺片筛选', async () => {
    const { wrapper, state } = await page()
    await state.openIssue()
    await flushPromises()

    expect(api.issueProductSpecs).toHaveBeenLastCalledWith({
      keyword: undefined,
      issueState: 'ALL',
      pageNum: 1,
      pageSize: 5,
    })
    expect(state.issueSpecs).toHaveLength(5)
    expect(state.issueSpecsTotal).toBe(6)
    expect(state.issueSpecPageSize).toBe(5)

    await state.changeIssueSpecPage(2)
    await flushPromises()
    expect(api.issueProductSpecs).toHaveBeenLastCalledWith({
      keyword: undefined,
      issueState: 'ALL',
      pageNum: 2,
      pageSize: 5,
    })
    expect(state.issueSpecs.map((row: any) => row.productId)).toEqual([6])

    state.issueSpecKeyword = 'M-6'
    await state.searchIssueSpecs()
    await flushPromises()
    expect(api.issueProductSpecs).toHaveBeenLastCalledWith({
      keyword: 'M-6',
      issueState: 'ALL',
      pageNum: 1,
      pageSize: 5,
    })
    expect(state.issueSpecs.map((row: any) => row.productId)).toEqual([6])

    state.issueSpecKeyword = ''
    await state.setIssueSpecFilter('MISSING')
    await flushPromises()
    expect(api.issueProductSpecs).toHaveBeenLastCalledWith({
      keyword: undefined,
      issueState: 'MISSING',
      pageNum: 1,
      pageSize: 5,
    })
    expect(state.issueSpecsTotal).toBe(5)
    expect(state.issueSpecs.every((row: any) => ['NONE', 'PARTIAL'].includes(row.issueState))).toBe(true)
    expect(state.issueSpecs.some((row: any) => row.issueState === 'PARTIAL')).toBe(true)
    wrapper.unmount()
  })

  it('分别显示实体片张数和色版覆盖，部分覆盖不能显示齐全', async () => {
    const { wrapper, state } = await page()
    await state.openIssue(); await flushPromises()
    expect(wrapper.text()).toContain('缺片产品菲林')
    expect(wrapper.text()).toContain('色版覆盖')
    expect(wrapper.text()).toContain('底片齐备情况')
    expect(wrapper.text()).toContain('1/5')
    expect(wrapper.text()).toContain('部分缺片')
    expect(wrapper.text()).toContain('缺 4 色版')
    expect(wrapper.text()).toContain('1 张')
    expect(wrapper.text()).toContain('无可用底片')
    expect(wrapper.text()).not.toContain('未出片产品菲林')
    const partial=state.issueSpecs.find((row:any)=>row.productId===2)
    expect(partial.coveredStyleCount).toBe(1)
    expect(partial.issueState).toBe('PARTIAL')
    wrapper.unmount()
  })

  it('只选缺片保留所有行和手工补制能力，并沿用部分选择必须上传底片图规则', async () => {
    const { wrapper, state } = await page()
    await state.openIssue(); await state.toggleIssueSpec(state.issueSpecs[0]); await flushPromises()
    expect(wrapper.text()).toContain('底片情况')
    expect(wrapper.text()).toContain('共版可用')
    expect(state.issueSelectedIds).toEqual([11, 12])
    expect(state.canSelectMissingStyles).toBe(true)
    await wrapper.findAll('button').find(b => b.text() === '只选缺片')!.trigger('click'); await flushPromises()
    expect(state.issueSelectedIds).toEqual([12])
    expect(state.issueStyleRows.map((row:any) => row.styleId)).toEqual([11,12])
    expect(state.issueDesignAuto).toBe(false)
    expect(state.canIssue).toBe(false)
    expect(wrapper.text()).toContain('必须上传本次出片的底片图')
    state.toggleIssueStyle(state.issueStyleRows[0]); await flushPromises()
    expect(state.issueSelectedIds).toEqual([12,11])
    expect(state.issueDesignAuto).toBe(true)
    wrapper.unmount()
  })

  it('未返回底片情况时不假报缺片，也不执行只选缺片', async () => {
    const { wrapper, state } = await page()
    api.productFilmLedger.mockResolvedValueOnce({ data: ledgerFor(1,[styleRow(11,{copySummary:undefined}),styleRow(12)]) })
    await state.openIssue(); await state.toggleIssueSpec(state.issueSpecs[0]); await flushPromises()
    expect(wrapper.text()).toContain('底片情况未加载')
    expect(state.canSelectMissingStyles).toBe(false)
    state.selectMissingIssueStyles()
    expect(state.issueSelectedIds).toEqual([11,12])
    wrapper.unmount()
  })

  it('底片情况明细按需加载片号和来源，失败可重试，关闭申请同时关闭明细', async () => {
    const { wrapper, state } = await page()
    await state.openIssue(); await state.toggleIssueSpec(state.issueSpecs[0]); await flushPromises()
    expect(api.styleResources).not.toHaveBeenCalled()
    api.styleResources.mockRejectedValueOnce(new Error('底片明细暂不可用'))
    await wrapper.findAll('button').find(b => b.text().includes('共版可用'))!.trigger('click'); await flushPromises()
    expect(api.styleResources).toHaveBeenLastCalledWith(11,'COPY',1,10)
    expect(wrapper.text()).toContain('底片明细暂不可用')
    api.styleResources.mockResolvedValue({ data: { records: [{ id: 1, no: 'FC-001', status: 'AVAILABLE', sources: [{ styleId: 31, styleNo: 'ST-31', productCode: 'P-3' }] }], total: 1, availableCount: 1, pageNum: 1, pageSize: 10 } })
    await wrapper.findAll('button').find(b => b.text() === '重试')!.trigger('click'); await flushPromises()
    expect(wrapper.text()).toContain('FC-001')
    expect(wrapper.text()).toContain('共版 · P-3')
    expect(wrapper.text()).toContain('ST-31')
    state.issueVisible = false; await flushPromises()
    expect(state.issueCopyStatusVisible).toBe(false)
    expect(wrapper.text()).not.toContain('FC-001')
    wrapper.unmount()
  })

  it('跨页保留选择，区域二按两列紧凑条展示并可移除', async () => {
    const { wrapper, state } = await page()
    await state.openIssue()
    await flushPromises()

    await state.toggleIssueSpec(state.issueSpecs[0])
    await flushPromises()
    expect(state.issueSelections.map((spec: any) => spec.productId)).toEqual([1])

    await state.changeIssueSpecPage(2)
    await flushPromises()
    expect(state.issueSpecs.map((row: any) => row.productId)).toEqual([6])
    await state.toggleIssueSpec(state.issueSpecs[0])
    await flushPromises()
    expect(state.issueSelections.map((spec: any) => spec.productId)).toEqual([1, 6])

    await state.changeIssueSpecPage(1)
    await flushPromises()
    expect(state.isIssueSpecSelected(1)).toBe(true)
    expect(state.isIssueSpecSelected(6)).toBe(true)
    expect(wrapper.findAll('.issue-selected-spec')).toHaveLength(2)
    expect(wrapper.find('.issue-selected-grid').exists()).toBe(true)

    const source = readFileSync('src/views/film-center/copies/index.vue', 'utf8')
    const grid = source.match(/\.issue-selected-grid\s*\{[^}]*\}/)?.[0] ?? ''
    expect(grid).toContain('grid-template-columns: repeat(2, minmax(0, 1fr))')
    expect(grid).toContain('max-height: 116px')
    expect(grid).toContain('overflow-y: auto')
    const dialog = source.match(/:global\(\.issue-dialog\)\s*\{[^}]*\}/)?.[0] ?? ''
    expect(dialog).toContain('max-height: calc(100vh - 10vh)')
    expect(source).toContain(
      ':global(.issue-dialog .el-dialog__body) { flex: 1 1 auto; min-height: 0; overflow-y: auto; }'
    )

    state.removeSelectedSpec(1)
    await flushPromises()
    expect(state.issueSelections.map((spec: any) => spec.productId)).toEqual([6])
    expect(state.isIssueSpecSelected(1)).toBe(false)
    wrapper.unmount()
  })

  it('区域三显示已选色版、共版只读标签并可移除；部分选择必须上传底片图', async () => {
    const { wrapper, state } = await page()
    await state.openIssue()
    await flushPromises()
    await state.toggleIssueSpec(state.issueSpecs[0])
    await flushPromises()

    expect(state.issueStyleRows.map((row: any) => row.styleId)).toEqual([11, 12])
    expect(state.issueStyleRows[0].coPlateGroupId).toBe(900)
    expect(state.issueStyleRows[0].coPlateLabel).toBe('ST-11、ST-31')
    expect(state.issueStyleRows.some((row: any) => row.styleId === 13)).toBe(false)
    expect(state.issueDesignAuto).toBe(true)

    state.removeIssueStyle(state.issueStyleRows[0])
    await flushPromises()
    expect(state.issueSelections[0].selectedStyleIds).toEqual([12])
    expect(state.issueDesignAuto).toBe(false)

    const warning = vi.spyOn(ElMessage, 'warning')
    await state.submitIssue()
    expect(warning).toHaveBeenCalledWith('请上传本次出片的底片图')
    expect(api.applyIssue).not.toHaveBeenCalled()

    state.issueDesignImage = 'data:image/png;base64,AAAA'
    await state.submitIssue()
    await flushPromises()
    const body = api.applyIssue.mock.calls[0][0] as FormData
    const command = JSON.parse(String(body.get('command')))
    expect(command.products).toEqual([{ productId: 1, styleIds: [12] }])
    expect(body.get('design')).toBeInstanceOf(File)
    warning.mockRestore()
    wrapper.unmount()
  })

  it('单产品全选自动使用档案设计图，提交不带上传图', async () => {
    const { wrapper, state } = await page()
    await state.openIssue()
    await flushPromises()
    await state.toggleIssueSpec(state.issueSpecs[0])
    await flushPromises()

    expect(state.issueDesignAuto).toBe(true)
    await state.submitIssue()
    await flushPromises()

    const body = api.applyIssue.mock.calls[0][0] as FormData
    expect(JSON.parse(String(body.get('command')))).toMatchObject({
      products: [{ productId: 1, styleIds: [11, 12] }],
      quantity: 1,
      unit: '张',
    })
    expect(body.get('design')).toBeNull()
    wrapper.unmount()
  })

  it('多产品必须上传，命令按产品分别带色版行，共版组不自动带出同组色版', async () => {
    const { wrapper, state } = await page()
    await state.openIssue()
    await flushPromises()
    await state.toggleIssueSpec(state.issueSpecs[0])
    await flushPromises()
    await state.toggleIssueSpec(state.issueSpecs[1])
    await flushPromises()

    expect(state.issueSelections).toHaveLength(2)
    expect(state.issueDesignAuto).toBe(false)
    state.issueDesignImage = 'data:image/png;base64,AAAA'
    await state.submitIssue()
    await flushPromises()

    const command = JSON.parse(
      String((api.applyIssue.mock.calls[0][0] as FormData).get('command'))
    )
    expect(command.products).toEqual([
      { productId: 1, styleIds: [11, 12] },
      { productId: 2, styleIds: [21] },
    ])
    expect(JSON.stringify(command.products)).not.toContain('31')
    wrapper.unmount()
  })

  it('从产品台账进入时预选焦点产品与指定色版', async () => {
    filmCenterStore.ui.focusProductId = '6'
    filmCenterStore.ui.pendingIssueStyleId = '62'
    const wrapper = mount(Copies as never, { global })
    await flushPromises()
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState

    expect(state.issueSelections.map((spec: any) => spec.productId)).toEqual([6])
    expect(state.issueSelections[0].selectedStyleIds).toEqual([62])
    wrapper.unmount()
  })
})
