import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { nextTick } from 'vue'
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
  createRouter: () => ({ push: vi.fn(), replace: vi.fn(), beforeEach: vi.fn(), afterEach: vi.fn(), onError: vi.fn() }),
  createWebHistory: () => ({}),
}))

const api = vi.hoisted(() => ({ listProductPage: vi.fn(), createProductArchive: vi.fn() }))
vi.mock('@/api/product', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/api/product')>()),
  listProductPage: api.listProductPage,
}))
vi.mock('@/api/product/film', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/product/film')>()
  return { ...actual, filmModelApi: { ...actual.filmModelApi, createProductArchive: api.createProductArchive, inkHistory: vi.fn().mockResolvedValue({ data: [] }) } }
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
  return mount(component as never, { global })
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

beforeEach(() => {
  resetFilmDemoData()
  push.mockClear()
  api.listProductPage.mockReset().mockResolvedValue({
    data: { records: [{ productId: 1, productCode: 'P-2612-003', productName: '抽屉盒' }] },
  })
  api.createProductArchive.mockReset().mockResolvedValue({
    data: { filmNo: 'FL-2612-003', versionNo: 1, status: 'PUBLISHED' },
  })
})

describe('菲林中心原型', () => {
  it('产品菲林台账只有一张 13 列色版明细表，无标签页与规范字段', async () => {
    const wrapper = mountPage(Products)
    await nextTick()
    await nextTick()

    expect(wrapper.findAll('.el-tabs')).toHaveLength(0)
    expect(wrapper.findAll('.style-ledger-table')).toHaveLength(1)

    const table = wrapper.find('.style-ledger-table')
    const columns = table.findAllComponents({ name: 'ElTableColumn' })
    expect(columns).toHaveLength(13)
    expect(columns.map((column) => column.props('label'))).toEqual([
      '缩略图',
      '色版号',
      '名称',
      '色号',
      '印法',
      '表面效果',
      '目数',
      '状态',
      '生效版本',
      '可用底片',
      '可用网版',
      '变更单号',
      '操作',
    ])

    const pageText = wrapper.text()
    expect(pageText).not.toContain('印刷规范 · 色版行')
    for (const field of ['油墨放置区', '网版放置区', '印序', '工艺标记', '规范备注', '发行日期', '页次']) {
      expect(pageText).not.toContain(field)
    }

    expect(wrapper.findAll('.style-ledger-table .el-table__row')).toHaveLength(4)
    expect(pageText).toContain('原 黑色')
    expect(pageText).toContain('原 9001')

    const actionLabels = wrapper.findAll('.style-ledger-table button').map((button) => button.text())
    for (const label of ['编辑', '复制', '发起变更', '出片', '详情']) {
      expect(actionLabels).toContain(label)
    }
  })

  it('工具栏可新建色版，发起变更跳到统一需求管理', async () => {
    const wrapper = mountPage(Products)
    const state = stateOf(wrapper)
    await nextTick()

    expect(wrapper.text()).toContain('新建色版')
    expect(wrapper.text()).toContain('刷新')
    state.addStyle()
    await nextTick()
    expect(productStyles('P-2612-001')).toHaveLength(5)
    expect(wrapper.findAll('.style-ledger-table .el-table__row')).toHaveLength(5)

    const changeButton = wrapper
      .findAll('.style-ledger-table button')
      .find((button) => button.text() === '发起变更')
    expect(changeButton).toBeTruthy()
    await changeButton!.trigger('click')

    expect(push).toHaveBeenCalledWith('/biz/requirement')
  })

  it('点色版行打开抽屉，展示版本历史与关联底片、关联网版', async () => {
    const wrapper = mountPage(Products)
    await nextTick()
    await nextTick()

    await wrapper.find('.style-ledger-table .el-table__row').trigger('click')
    await nextTick()

    const drawer = wrapper.find('.style-detail-drawer')
    expect(drawer.exists()).toBe(true)
    expect(drawer.text()).toContain('版本历史')
    expect(drawer.text()).toContain('关联底片')
    expect(drawer.text()).toContain('关联网版')
    expect(drawer.text()).toContain('CP-2612-0001')
    expect(drawer.text()).toContain('PL-2612-0001')
  })

  it('「查看印刷规范」带产品主键跳作业规范页', async () => {
    const wrapper = mountPage(Products)
    await nextTick()

    const jump = wrapper.findAll('button').find((button) => button.text().includes('查看印刷规范'))
    expect(jump).toBeTruthy()
    await jump!.trigger('click')

    expect(push).toHaveBeenCalledWith('/engineering/product-spec?productId=21001')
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

  it('4 个原型页面均可挂载且右上角带「原型 · 演示数据」标记', async () => {
    const pages = [Products, Copies, Plates, Trace]
    for (const page of pages) {
      const wrapper = mountPage(page)
      await nextTick()
      expect(wrapper.text()).toContain('原型 · 演示数据')
      expect(wrapper.text()).not.toContain('样式')
      wrapper.unmount()
    }
  })

  it('新建菲林：一张表单建主档与首版 V1，色版行全部指向 V1', async () => {
    const wrapper = mountPage(Products)
    const state = stateOf(wrapper)
    state.openCreate()
    await flushPromises()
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
    const before = filmCenterStore.products.length
    const image = 'data:image/png;base64,AAAA'

    state.openCreate()
    state.form.productCode = ''
    state.submitCreate()
    expect(filmCenterStore.products.length).toBe(before)

    state.form.productCode = 'P-2612-004'
    state.onProductChange('P-2612-004')
    state.form.rows[0].name = '覆黑'
    state.form.rows[0].image = image
    state.submitCreate()
    expect(filmCenterStore.products.length).toBe(before)

    state.form.designImage = image
    state.form.rows[0].name = ''
    state.submitCreate()
    expect(filmCenterStore.products.length).toBe(before)

    state.form.rows[0].name = '覆黑'
    state.form.rows[0].image = ''
    state.submitCreate()
    expect(filmCenterStore.products.length).toBe(before)
  })

  it('编辑色版与编辑菲林只改主数据，不产生新版本', async () => {
    const wrapper = mountPage(Products)
    const state = stateOf(wrapper)
    const style = productStyles('P-2612-001')[0]
    const versionBefore = productStyles('P-2612-001')[0].effectiveVersion

    state.openStyleEdit(style)
    state.styleEditForm.name = '覆黑改'
    state.styleEditForm.mesh = 260
    state.submitStyleEdit()
    await nextTick()
    expect(styleById(style.id)?.name).toBe('覆黑改')
    expect(styleById(style.id)?.mesh).toBe(260)
    expect(styleById(style.id)?.effectiveVersion).toBe(versionBefore)

    const product = filmCenterStore.products.find((item) => item.id === 'P-2612-001')!
    state.openEditFilm()
    state.filmEditForm.name = '覆膜盒（改）'
    state.filmEditForm.designImage = 'data:image/png;base64,BBBB'
    state.submitFilmEdit()
    await nextTick()
    expect(productById('P-2612-001')?.name).toBe('覆膜盒（改）')
    expect(productById('P-2612-001')?.designImage).toBe('data:image/png;base64,BBBB')
    expect(product.id).toBe('P-2612-001')
  })

  it('复制色版行：新增一行、生效版本继承原行', async () => {
    const wrapper = mountPage(Products)
    const state = stateOf(wrapper)
    const before = productStyles('P-2612-001').length
    const source = productStyles('P-2612-001')[0]

    state.copyStyleRow(source)
    await nextTick()
    const styles = productStyles('P-2612-001')
    expect(styles).toHaveLength(before + 1)
    const copy = styles[styles.length - 1]
    expect(copy.effectiveVersion).toBe(source.effectiveVersion)
    expect(copy.name).toContain('副本')
  })
})
