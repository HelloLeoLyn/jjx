import { beforeEach, describe, expect, it, vi } from 'vitest'
import { mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import Products from '../products/index.vue'
import Changes from '../changes/index.vue'
import Issue from '../issue/index.vue'
import Kit from '../kit/index.vue'
import Styles from '../styles/index.vue'
import Impact from '../impact/index.vue'
import Copies from '../copies/index.vue'
import Plates from '../plates/index.vue'
import Trace from '../trace/index.vue'
import {
  FilmCenterChangeStatusEnum,
  FilmCenterEffectiveModeEnum,
  FilmCenterImpactJudgmentEnum,
  FilmCenterKitMatchEnum,
  FilmCenterSpecGroupEnum,
} from '../enums'
import {
  buildTraceTree,
  changeImpact,
  filmCenterStore,
  issueFilmCopies,
  plateFromCopy,
  productById,
  productCopies,
  productSpec,
  productStyles,
  publishedVersionNo,
  resetFilmDemoData,
  specRowById,
  styleById,
} from '../mock'
import type { TraceNode } from '../mock'

const push = vi.hoisted(() => vi.fn())

vi.mock('vue-router', () => ({ useRouter: () => ({ push }) }))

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
})

describe('菲林中心原型', () => {
  it('台账渲染 12 个色版行（10 行反印），并可从改色入口预选该行跳到变更单', async () => {
    const wrapper = mountPage(Products)
    const state = stateOf(wrapper)
    await nextTick()
    await nextTick()

    expect(wrapper.findAll('.spec-plate-table .el-table__row')).toHaveLength(12)
    expect(state.specRows).toHaveLength(12)
    expect(
      state.specRows.filter((row: any) => row.group === FilmCenterSpecGroupEnum.REVERSE.value)
    ).toHaveLength(10)
    expect(wrapper.text()).toContain('81-0787')
    expect(wrapper.text()).toContain('JTT-1003MEML')
    expect(wrapper.text()).toContain('原型 · 演示数据')

    expect(state.styles).toHaveLength(4)
    expect(state.styles.filter((row: any) => row.effectiveVersion === 1)).toHaveLength(3)
    expect(state.styles.find((row: any) => row.styleNo === 'ST-2612-0003')?.effectiveVersion).toBe(2)

    const changeButton = wrapper
      .findAll('button')
      .find((button) => button.text().includes('改色'))
    expect(changeButton).toBeTruthy()
    await changeButton!.trigger('click')

    expect(filmCenterStore.ui.pendingChangeStyleId).toBe('ST-2612-0001')
    expect(push).toHaveBeenCalledWith('/film-center/changes')
  })

  it('提交变更并立即生效后，只有目标行切到 V2，其它行保持原版本', async () => {
    filmCenterStore.ui.pendingChangeStyleId = 'ST-2612-0001'
    const wrapper = mountPage(Changes)
    const state = stateOf(wrapper)
    await nextTick()

    expect(state.form.styleId).toBe('ST-2612-0001')
    expect(state.form.newColorNo).toBe('9012')
    state.form.newColorNo = '9013'
    state.form.mode = FilmCenterEffectiveModeEnum.IMMEDIATE.value
    state.submit(true)
    await nextTick()

    expect(styleById('ST-2612-0001')?.effectiveVersion).toBe(2)
    expect(styleById('ST-2612-0001')?.colorNo).toBe('9013')
    expect(styleById('ST-2612-0002')?.effectiveVersion).toBe(1)
    expect(styleById('ST-2612-0004')?.effectiveVersion).toBe(1)

    const change = filmCenterStore.changes.find((row) => row.no === 'C-2612-002')
    expect(change?.status).toBe(FilmCenterChangeStatusEnum.EFFECTIVE.value)
    expect(change?.mode).toBe(FilmCenterEffectiveModeEnum.IMMEDIATE.value)
    expect(state.rows.some((row: any) => row.no === 'C-2612-002')).toBe(true)
  })

  it('出片页勾选 2 行只生成一条覆盖这 2 行的实体片', async () => {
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
    expect(wrapper.text()).toContain(created.no)
  })

  it('齐套匹配覆盖 UNIQUE / RULE / 旧片沿用 / 缺口 并给出具体原因', async () => {
    const wrapper = mountPage(Kit)
    const state = stateOf(wrapper)
    await nextTick()

    const kinds = state.matches.map((row: any) => row.kind)
    expect(kinds).toEqual([
      FilmCenterKitMatchEnum.UNIQUE.value,
      FilmCenterKitMatchEnum.RULE.value,
      FilmCenterKitMatchEnum.CARRY_OVER.value,
      FilmCenterKitMatchEnum.GAP.value,
    ])

    const rule = state.matches[1]
    expect(rule.candidates).toHaveLength(2)
    expect(rule.plate.no).toBe('PL-2612-0002')
    expect(rule.reason).toContain('覆盖色版最少')

    const carry = state.matches[2]
    expect(carry.plate.no).toBe('PL-2612-0001')
    expect(carry.reason).toContain('旧料用完')

    const gap = state.matches[3]
    expect(gap.reason).toContain('需要 V1 的片')
    expect(gap.reason).toContain('需重出')
    expect(wrapper.text()).toContain('原型 · 演示数据')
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
    const wrapper = mountPage(Kit)
    const state = stateOf(wrapper)
    await nextTick()

    const row4 = state.matches.find((row: any) => row.style.id === 'ST-2612-0004')
    expect(row4.kind).toBe(FilmCenterKitMatchEnum.UNIQUE.value)
    expect(row4.plate.no).toBe(plate.no)
    expect(state.matches.find((row: any) => row.style.id === 'ST-2612-0002').candidates.length).toBe(3)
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

  it('9 个原型页面均可挂载且右上角带「原型 · 演示数据」标记', async () => {
    const pages = [Products, Styles, Changes, Impact, Issue, Copies, Plates, Kit, Trace]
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
    await nextTick()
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
    state.form.rows[1].image = image
    state.copyRow(state.form.rows[0])

    state.submitCreate()
    await nextTick()

    const created = filmCenterStore.products.find((product) => product.id === 'P-2612-003')
    expect(created).toBeTruthy()
    expect(created?.filmNo).toBe('FL-2612-003')
    expect(created?.designImage).toBe(image)
    expect(productStyles('P-2612-003')).toHaveLength(3)
    expect(productStyles('P-2612-003').every((style) => style.effectiveVersion === 1)).toBe(true)
    expect(productStyles('P-2612-003').every((style) => style.image === image)).toBe(true)
    expect(publishedVersionNo('P-2612-003')).toBe(1)
    expect(state.selectedProductId).toBe('P-2612-003')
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

describe('产品菲林台账 · 文档层（dev-20261208-013）', () => {
  it('点色版行单元格直接编辑，失焦后写回 mock', async () => {
    const wrapper = mountPage(Products)
    await nextTick()
    await nextTick()

    const target = filmCenterStore.specRows.find((row) => row.colorNo === 'Pantone Blue 072C')!
    const cell = wrapper.findAll('.spec-cell').find((item) => item.text() === 'Pantone Blue 072C')
    expect(cell).toBeTruthy()
    await cell!.trigger('click')
    await nextTick()

    const input = wrapper.find('.spec-cell-input')
    expect(input.exists()).toBe(true)
    await input.setValue('Pantone 300C')
    await input.trigger('blur')
    await nextTick()

    expect(specRowById(target.id)?.colorNo).toBe('Pantone 300C')
    expect(wrapper.text()).toContain('Pantone 300C')
  })

  it('「查看印刷规范」带产品主键跳作业规范页', async () => {
    const wrapper = mountPage(Products)
    await nextTick()

    const jump = wrapper.findAll('button').find((button) => button.text().includes('查看印刷规范'))
    expect(jump).toBeTruthy()
    await jump!.trigger('click')

    expect(push).toHaveBeenCalledWith('/engineering/product-spec?productId=21001')
  })

  it('没有规范的产品走空态，新建规范后写回 mock 并渲染头卡', async () => {
    const wrapper = mountPage(Products)
    const state = stateOf(wrapper)
    state.selectProduct('P-2612-002')
    await nextTick()

    expect(wrapper.text()).toContain('该产品还没有印刷规范')
    expect(productSpec('P-2612-002')).toBeUndefined()

    state.openSpecForm('create')
    state.specForm.name = '81-0800'
    state.specForm.no = 'JTT-1003MEML-2'
    state.submitSpecForm()
    await nextTick()

    const created = productSpec('P-2612-002')
    expect(created?.no).toBe('JTT-1003MEML-2')
    expect(created?.revision).toBe('A/1')
    expect(wrapper.text()).toContain('81-0800')
  })

  it('发起变更只标记待定版修订，不直接改当前修订', async () => {
    const wrapper = mountPage(Products)
    const state = stateOf(wrapper)
    await nextTick()

    state.startRevision()
    await nextTick()

    expect(productSpec('P-2612-001')?.pendingRevision).toBe('A/2')
    expect(productSpec('P-2612-001')?.revision).toBe('A/1')
    expect(wrapper.text()).toContain('修订中 A/2')
  })
})
