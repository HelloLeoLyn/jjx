import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import { createPinia } from 'pinia'
import Products from '../products/index.vue'
import Issue from '../components/FilmIssuePanel.vue'
import Copies from '../copies/index.vue'
import Plates from '../plates/index.vue'
import Trace from '../trace/index.vue'
import {
  FilmCenterChangeStatusEnum,
  FilmCenterEffectiveModeEnum,
  FilmCenterImpactJudgmentEnum,
  FilmCenterKitMatchEnum,
} from '../enums'
import {
  buildTraceTree,
  changeImpact,
  filmCenterStore,
  issueFilmCopies,
  kitMatches,
  submitStyleChange,
  plateFromCopy,
  productById,
  productCopies,
  productStyles,
  publishedVersionNo,
  resetFilmDemoData,
  styleById,
} from '../mock'
import type { TraceNode } from '../mock'

const push = vi.hoisted(() => vi.fn())

vi.mock('vue-router', () => ({
  useRouter: () => ({ push }),
  useRoute: () => ({ query: {} }),
  createRouter: () => ({ push: vi.fn(), replace: vi.fn(), beforeEach: vi.fn(), afterEach: vi.fn(), onError: vi.fn() }),
  createWebHistory: () => ({}),
}))

const api = vi.hoisted(() => ({
  listProductPage: vi.fn(),
  createProductArchive: vi.fn(),
  productFilmLedger: vi.fn(),
  copies: vi.fn(),
  plates: vi.fn(),
  copyEngineering: vi.fn(),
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
      createProductArchive: api.createProductArchive,
      archivedProductIds: vi.fn().mockResolvedValue({ data: [] }),
      inkHistory: vi.fn().mockResolvedValue({ data: [] }),
      productFilmLedger: api.productFilmLedger,
      copies: api.copies,
      plates: api.plates,
      copyEngineering: api.copyEngineering,
    },
    filmVersionApi: { ...actual.filmVersionApi, versions: api.versions, detail: api.versionDetail },
  }
})
vi.mock('@/api/engineering/resource', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/engineering/resource')>()
  return {
    ...actual,
    engineeringResourceApi: { ...actual.engineeringResourceApi, listPrintFrames: api.frames },
  }
})

const global = {
  stubs: {
    ElDrawer: {
      props: ['modelValue'],
      template: '<div v-if="modelValue"><slot /><slot name="footer" /></div>',
    },
  },
}

function mountPage(component: unknown) {
  return mount(component as never, { global: { ...global, plugins: [createPinia()] } })
}

function stateOf(wrapper: ReturnType<typeof mountPage>) {
  return (wrapper.vm as unknown as { $: { setupState: Record<string, any> } }).$.setupState
}

function collectKinds(nodes: TraceNode[]): string[] {
  return nodes.flatMap((node) => [node.kind, ...collectKinds(node.children || [])])
}

function findNode(nodes: TraceNode[], kind: string): TraceNode | undefined {
  for (const node of nodes) {
    if (node.kind === kind) return node
    const found = findNode(node.children || [], kind)
    if (found) return found
  }
  return undefined
}

function ledgerRow(productId: number, styleId: number, styleNo: string, effectiveVersionNo: number, copies: number, plates: number) {
  return {
    styleId, styleNo, name: styleNo === 'ST-1' ? '覆黑' : '烫金', colorNo: styleNo === 'ST-1' ? '9001' : '9002',
    printSide: '丝印', finish: '哑光', mesh: 300, status: 'ACTIVE', imageFileId: 9000 + styleId,
    effectiveVersionId: 10 + effectiveVersionNo, effectiveVersionNo, availableCopyCount: copies, availablePlateCount: plates,
  }
}
function ledger(productId = 1) {
  if (productId === 2) {
    return {
      product: { productId: 2, productCode: 'P-2612-004', productName: '手提袋' },
      hasArchive: false, filmNo: null, master: null, currentVersion: null, styles: [],
      summary: { styleCount: 0, availableCopyCount: 0, availablePlateCount: 0 },
    }
  }
  return {
    product: { productId: 1, productCode: 'P-2612-003', productName: '抽屉盒' },
    hasArchive: true, filmNo: 'FL-2612-003', master: { masterId: 1, productId: 1, revision: 2 },
    currentVersion: { versionId: 12, versionNo: 2, status: 'PUBLISHED' },
    styles: [ledgerRow(1, 1, 'ST-1', 1, 1, 1), ledgerRow(1, 2, 'ST-2', 2, 0, 1)],
    summary: { styleCount: 2, availableCopyCount: 1, availablePlateCount: 2 },
  }
}

beforeEach(() => {
  resetFilmDemoData()
  push.mockClear()
  api.listProductPage.mockReset().mockResolvedValue({
    data: { records: [
      { productId: 1, productCode: 'P-2612-003', productName: '抽屉盒' },
      { productId: 2, productCode: 'P-2612-004', productName: '手提袋' },
    ] },
  })
  api.createProductArchive.mockReset().mockResolvedValue({
    data: { productId: 1, filmNo: 'FL-2612-003', versionNo: 1, status: 'PUBLISHED' },
  })
  api.productFilmLedger.mockReset().mockImplementation((productId: number) => Promise.resolve({ data: ledger(productId) }))
  api.copies.mockReset().mockResolvedValue({ data: { records: [], total: 0 } })
  api.plates.mockReset().mockResolvedValue({ data: { records: [], total: 0 } })
  api.copyEngineering.mockReset().mockResolvedValue({ data: null })
  api.versions.mockReset().mockResolvedValue({ data: { records: [] } })
  api.versionDetail.mockReset().mockResolvedValue({ data: { content: { styles: [] } } })
  api.frames.mockReset().mockResolvedValue({ data: { records: [], total: 0 } })
})

describe('菲林中心原型', () => {
  it('产品菲林台账展示真实主档、当前版本、色版行与可用片版统计', async () => {
    const wrapper = mountPage(Products)
    await flushPromises()

    const table = wrapper.find('.style-ledger-table')
    expect(table.exists()).toBe(true)
    const columns = table.findAllComponents({ name: 'ElTableColumn' })
    expect(columns.map((column) => column.props('label'))).toEqual([
      '缩略图', '色版号', '名称', '色号', '印法 / 要求', '色版备注', '目数',
      '状态', '生效版本', '可用底片', '可用网版', '操作',
    ])
    const rows = wrapper.findAll('.style-ledger-table .el-table__row')
    expect(rows).toHaveLength(2)
    expect(rows[0].text()).toContain('ST-1')
    expect(rows[0].text()).toContain('V1')
    expect(rows[1].text()).toContain('ST-2')
    expect(rows[1].text()).toContain('V2')
    expect(wrapper.text()).toContain('最新菲林版本 V2（已发布）')
    expect(wrapper.text()).toContain('菲林 FL-2612-003 · 2 个色版行')
  })

  it('切换产品重新加载对应台账，数据不串', async () => {
    const wrapper = mountPage(Products)
    await flushPromises()
    expect(api.productFilmLedger).toHaveBeenLastCalledWith(1)

    const items = wrapper.findAll('.product-item')
    await items[1].trigger('click')
    await flushPromises()
    expect(api.productFilmLedger).toHaveBeenLastCalledWith(2)
    expect(wrapper.text()).toContain('该产品还没有菲林规范')

    await wrapper.findAll('.product-item')[0].trigger('click')
    await flushPromises()
    expect(api.productFilmLedger).toHaveBeenLastCalledWith(1)
    expect(wrapper.findAll('.style-ledger-table .el-table__row')).toHaveLength(2)
  })

  it('快速切换产品时迟到的旧响应不会覆盖当前台账', async () => {
    let resolveFirst: any
    let resolveSecond: any
    api.productFilmLedger
      .mockImplementationOnce(() => new Promise((resolve) => { resolveFirst = resolve }))
      .mockImplementationOnce(() => new Promise((resolve) => { resolveSecond = resolve }))
    const wrapper = mountPage(Products)
    await flushPromises()
    await wrapper.findAll('.product-item')[1].trigger('click')
    await flushPromises()

    resolveSecond({ data: ledger(2) })
    await flushPromises()
    resolveFirst({ data: ledger(1) })
    await flushPromises()

    expect(wrapper.text()).toContain('该产品还没有菲林规范')
    expect(wrapper.text()).not.toContain('菲林 FL-2612-003')
  })

  it('无规范产品显示空态，可直接进入新建菲林', async () => {
    const wrapper = mountPage(Products)
    await flushPromises()
    await wrapper.findAll('.product-item')[1].trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('该产品还没有菲林规范')

    const create = wrapper.findAll('button').find((button) => button.text() === '新建菲林规范')
    expect(create).toBeTruthy()
    await create!.trigger('click')
    await flushPromises()
    expect((wrapper.vm as any).$.setupState.createVisible).toBe(true)
    expect((wrapper.vm as any).$.setupState.form.productCode).toBe('P-2612-004')
  })

  it('「查看印刷规范」带真实产品主键跳作业规范页', async () => {
    const wrapper = mountPage(Products)
    await flushPromises()

    const jump = wrapper.findAll('button').find((button) => button.text().includes('查看印刷规范'))
    expect(jump).toBeTruthy()
    await jump!.trigger('click')
    expect(push).toHaveBeenCalledWith('/engineering/work-spec?productId=1')
  })

  it('出片面板勾选2行只生成一张覆盖这2行的底片', async () => {
    const wrapper = mountPage(Issue)
    const state = stateOf(wrapper)
    await nextTick()
    const before = productCopies('P-2612-001').length

    state.toggleStyle('ST-2612-0002')
    state.toggleStyle('ST-2612-0004')
    state.versionMode = 'ROW'
    state.generate()
    await nextTick()

    const copies = productCopies('P-2612-001')
    expect(copies).toHaveLength(before + 1)
    const created = filmCenterStore.copies[0]
    expect(created.covers).toHaveLength(2)
    expect(created.covers.map((row) => row.styleId).sort()).toEqual(['ST-2612-0002', 'ST-2612-0004'])
    expect(created.covers.every((row) => row.versionNo === 1)).toBe(true)
    expect(filmCenterStore.ui.lastIssuedCopyIds).toContain(created.id)
    expect(wrapper.emitted('created')?.[0]?.[0]).toEqual(created)
  })

  it('齐套匹配覆盖 UNIQUE / RULE / 旧片沿用 / 缺口 并给出具体原因', async () => {
    const matches = kitMatches('P-2612-001')
    const kinds = matches.map((row: any) => row.kind)
    expect(kinds).toEqual([
      FilmCenterKitMatchEnum.UNIQUE.value,
      FilmCenterKitMatchEnum.RULE.value,
      FilmCenterKitMatchEnum.CARRY_OVER.value,
      FilmCenterKitMatchEnum.GAP.value,
    ])

    const rule = matches[1]
    expect(rule.candidates).toHaveLength(2)
    expect(rule.plate.no).toBe('PL-2612-0002')
    expect(rule.reason).toContain('覆盖色版最少')

    const carry = matches[2]
    expect(carry.plate.no).toBe('PL-2612-0001')
    expect(carry.reason).toContain('旧料用完')

    const gap = matches[3]
    expect(gap.reason).toContain('需要 V1 的片')
    expect(gap.reason).toContain('需重出')
  })

  it('出片 2 行后晒版，新网版进入齐套候选并补齐缺口', async () => {
    const copy = issueFilmCopies({
      productId: 'P-2612-001',
      styleIds: ['ST-2612-0002', 'ST-2612-0004'],
      versionMode: 'ROW',
    })
    const plate = plateFromCopy(copy.id)

    expect(plate.covers).toHaveLength(2)
    expect(plate.status).toBe('RELEASED')
    const matches = kitMatches('P-2612-001')
    const row4 = matches.find((row: any) => row.style.id === 'ST-2612-0004')
    expect(row4.kind).toBe(FilmCenterKitMatchEnum.UNIQUE.value)
    expect(row4.plate.no).toBe(plate.no)
    expect(matches.find((row: any) => row.style.id === 'ST-2612-0002').candidates.length).toBe(3)
  })

  it('影响面按生效方式判定旧片，追溯树覆盖产品到网版全部层级', async () => {
    const impact = changeImpact('C-2612-001')
    expect(impact?.routes).toHaveLength(2)
    expect(impact?.workOrders).toHaveLength(1)
    expect(impact?.plates.length).toBeGreaterThan(0)
    expect(impact?.judgments[0].judgment).toBe(FilmCenterImpactJudgmentEnum.REUSABLE.value)

    const tree = buildTraceTree('P-2612-001')
    const kinds = new Set(collectKinds(tree))
    expect(kinds.has('product')).toBe(true)
    expect(kinds.has('film')).toBe(true)
    expect(kinds.has('style')).toBe(true)
    expect(kinds.has('version')).toBe(true)
    expect(kinds.has('change')).toBe(true)
    expect(kinds.has('copy')).toBe(true)
    expect(kinds.has('plate')).toBe(true)

    const changeNode = findNode(tree, 'change')
    expect(changeNode?.refId).toBe('C-2612-001')
  })

  it('四页均可挂载且不再显示「原型 · 演示数据」标记', async () => {
    const pages = [Products, Copies, Plates, Trace]
    for (const page of pages) {
      const wrapper = mountPage(page)
      await flushPromises()
      expect(wrapper.text()).not.toContain('原型 · 演示数据')
      wrapper.unmount()
    }
  })

  it('新建菲林：一张表单建主档与首版 V1，色版行全部指向 V1', async () => {
    const wrapper = mountPage(Products)
    const state = stateOf(wrapper)
    await state.openCreate()
    expect(state.createVisible).toBe(true)

    const image = 'data:image/png;base64,AAAA'
    state.form.productCode = 'P-2612-003'
    state.onProductChange('P-2612-003')
    expect(state.form.filmName).toBe('抽屉盒')
    state.form.designImage = image
    state.form.rows[0].name = '覆黑'
    state.form.rows[0].colorNo = '9001'
    state.form.rows[0].image = image
    state.addStyleRow()
    state.form.rows[1].name = '覆红'
    state.form.rows[1].colorNo = '9002'
    state.form.rows[1].image = image
    state.copyRow(state.form.rows[0])

    await state.submitCreate()

    expect(api.createProductArchive).toHaveBeenCalledTimes(1)
    const body = api.createProductArchive.mock.calls[0][0] as FormData
    expect(JSON.parse(String(body.get('command')))).toMatchObject({
      productId: 1,
      filmName: '抽屉盒',
      styles: [{ name: '覆黑', colorNo: '9001' }, { name: '覆红', colorNo: '9002' }, { name: '覆黑副本', colorNo: '9001' }],
    })
    expect(body.getAll('images')).toHaveLength(3)
    expect(body.get('imageSlots')).toBe('[0,1,2]')
    expect(state.createVisible).toBe(false)
  })

  it('新建菲林：缺产品、缺母图、缺色版图案、缺名称时都拒绝建档', async () => {
    const wrapper = mountPage(Products)
    const state = stateOf(wrapper)
    const image = 'data:image/png;base64,AAAA'

    await state.openCreate()
    state.form.productCode = ''
    await state.submitCreate()
    expect(api.createProductArchive).not.toHaveBeenCalled()

    state.form.productCode = 'P-2612-004'
    state.onProductChange('P-2612-004')
    state.form.rows[0].name = '覆黑'
    state.form.rows[0].image = image
    await state.submitCreate()
    expect(api.createProductArchive).not.toHaveBeenCalled()

    state.form.designImage = image
    state.form.rows[0].name = ''
    await state.submitCreate()
    expect(api.createProductArchive).not.toHaveBeenCalled()

    state.form.rows[0].name = '覆黑'
    state.form.rows[0].image = ''
    await state.submitCreate()
    expect(api.createProductArchive).not.toHaveBeenCalled()
  })

})
