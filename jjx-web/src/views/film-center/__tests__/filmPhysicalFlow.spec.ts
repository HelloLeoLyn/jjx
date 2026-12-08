import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import IssuePanel from '../components/FilmIssuePanel.vue'
import Copies from '../copies/index.vue'
import Plates from '../plates/index.vue'
import Products from '../products/index.vue'
import { FILM_CENTER_MENUS } from '../nav'
import { FilmCenterCopySourceEnum as Source, FilmCenterCopyStateEnum as CopyState, FilmCenterPlateStateEnum as PlateState } from '../enums'
import {
  buildTraceTree, coveredProductIds, createFilmImposition, filmCenterStore,
  issueFilmCopies, issueFromImposition, plateFromCopy, productCopies, productPlates,
  resetFilmDemoData, scrapFilmPlate, washFilmPlate,
} from '../mock'
import type { FilmLayoutRow, TraceNode } from '../mock'
const push = vi.hoisted(() => vi.fn())
vi.mock('vue-router', () => ({
  useRouter: () => ({ push }),
  createRouter: () => ({ push: vi.fn(), replace: vi.fn(), beforeEach: vi.fn(), afterEach: vi.fn(), onError: vi.fn() }),
  createWebHistory: () => ({}),
}))
const global = { stubs: {
  AppDialog: { props: ['modelValue', 'title'], template: '<section v-if="modelValue" :aria-label="title"><slot /><slot name="footer" /></section>' },
  ElDrawer: { props: ['modelValue'], template: '<div v-if="modelValue"><slot /></div>' },
} }
function stateOf(wrapper: any): any { return wrapper.vm.$.setupState }
function flatten(nodes: TraceNode[]): TraceNode[] { return nodes.flatMap((node) => [node, ...flatten(node.children || [])]) }
function layout(styleId: string, versionNo = 1, x = 0): FilmLayoutRow { return { styleId, versionNo, x, y: 20, rotation: 90 } }
function sharedCopy() {
  const imposition = createFilmImposition('跨产品共版', [layout('ST-2612-0003', 2), layout('ST-2612-0101', 1, 120)])
  return { imposition, copy: issueFromImposition(imposition.id) }
}
beforeEach(() => { resetFilmDemoData(); push.mockClear() })

describe('定稿四页与实物层', () => {
  it('只保留四项页内导航；产品发起变更进入统一需求，出片进入底片并预选当前行', async () => {
    expect(FILM_CENTER_MENUS.map((row) => row.label)).toEqual(['产品菲林', '底片', '网版', '整链追溯'])
    const wrapper = mount(Products, { global })
    const state = stateOf(wrapper)
    state.openChange(filmCenterStore.styles[0])
    expect(push).toHaveBeenLastCalledWith('/biz/requirement')
    state.openIssue(filmCenterStore.styles[2])
    expect(push).toHaveBeenLastCalledWith('/film-center/copies')
    const copies = mount(Copies, { global })
    await flushPromises()
    expect(stateOf(copies).issueVisible).toBe(true)
    expect(stateOf(copies.findComponent(IssuePanel)).selectedIds).toEqual(['ST-2612-0003'])
    wrapper.unmount(); copies.unmount()
  })

  it('跨产品拼版可在底片页内勾选色版、填位置并保存，按拼版出片后列表可查看来源', async () => {
    const wrapper = mount(IssuePanel, { global })
    const state = stateOf(wrapper)
    state.sourceMode = Source.IMPOSITION.value
    await flushPromises()
    await wrapper.find('.el-collapse-item__header').trigger('click')
    await flushPromises()
    await wrapper.find('input[placeholder="拼版名称"]').setValue('盒盖共版')
    const selection = wrapper.findAll('.el-table__body input[type="checkbox"]')
    await selection[0].setValue(true)
    await selection[4].setValue(true)
    expect(state.layoutRows.map((row: FilmLayoutRow) => row.styleId)).toEqual(['ST-2612-0001', 'ST-2612-0101'])
    state.layoutRows[1].x = 125
    state.layoutRows[1].rotation = 90
    await wrapper.findAll('button').find((button) => button.text() === '保存拼版作为来源')!.trigger('click')
    expect(filmCenterStore.impositions).toHaveLength(1)
    await wrapper.findAll('button').find((button) => button.text() === '生成底片')!.trigger('click')
    const created = filmCenterStore.copies[0]
    expect(created.sourceType).toBe(Source.IMPOSITION.value)
    expect(coveredProductIds(created.covers)).toEqual(['P-2612-001', 'P-2612-002'])
    expect(created.productId).toBe('')
    expect(productCopies('P-2612-001')).toContain(created)
    expect(productCopies('P-2612-002')).toContain(created)
    expect(filmCenterStore.impositions[0].covers[1].x).toBe(125)
    const copies = mount(Copies, { global })
    await flushPromises()
    expect(copies.text()).toContain('盒盖共版')
    expect(copies.text()).toContain('V1')
    wrapper.unmount(); copies.unmount()
  })

  it('拼版与底片冻结各行来源版本/变更；随后修改源色版不会改写已出底片', () => {
    const { imposition, copy } = sharedCopy()
    const snapshot = JSON.stringify(copy.covers)
    expect(copy.covers[0].sourceChangeNo).toBe('C-2612-001')
    filmCenterStore.styles[2].effectiveVersion = 3
    filmCenterStore.styles[2].colorNo = '新色号'
    imposition.covers[0].x = 999
    expect(JSON.stringify(copy.covers)).toBe(snapshot)
    expect(copy.covers[0].versionNo).toBe(2)
  })

  it('网版页仅保存本次勾选覆盖；洗版/报废保留色版、版本及两次状态历史', async () => {
    const { copy } = sharedCopy()
    const wrapper = mount(Plates, { global })
    const state = stateOf(wrapper)
    expect(state.selectedCopyId).toBe(copy.id)
    state.actualStyleIds = ['ST-2612-0101']
    await flushPromises()
    await wrapper.findAll('button').find((button) => button.text() === '晒版并记录实际覆盖')!.trigger('click')
    const plate = filmCenterStore.plates[0]
    const covers = JSON.stringify(plate.covers)
    expect(plate.covers.map((row) => row.styleId)).toEqual(['ST-2612-0101'])
    expect(productPlates('P-2612-001')).not.toContain(plate)
    expect(productPlates('P-2612-002')).toContain(plate)
    const firstRow = () => wrapper.find('.el-table__body .el-table__row')
    await firstRow().findAll('button').find((button) => button.text() === '洗版')!.trigger('click')
    expect(plate.status).toBe(PlateState.WASHED.value)
    await firstRow().findAll('button').find((button) => button.text() === '报废')!.trigger('click')
    expect(plate.status).toBe(PlateState.SCRAPPED.value)
    expect(plate.history?.map((event) => event.to)).toEqual([PlateState.WASHED.value, PlateState.SCRAPPED.value])
    expect(JSON.stringify(plate.covers)).toBe(covers)
    expect(plate.washedAt && plate.scrappedAt).toBeTruthy()
    expect(() => washFilmPlate(plate.id)).toThrow()
    expect(() => scrapFilmPlate(plate.id)).toThrow()
    wrapper.unmount()
  })

  it('产品→色版→版本/变更→拼版→底片→网版串联；未实际晒到的色版不虚挂网版', () => {
    const { imposition, copy } = sharedCopy()
    const plate = plateFromCopy(copy.id, ['ST-2612-0003'])
    washFilmPlate(plate.id)
    scrapFilmPlate(plate.id)
    const nodes = flatten(buildTraceTree('P-2612-001'))
    const change = nodes.find((node) => node.kind === 'change' && node.refId === 'C-2612-001')!
    const impositionNode = flatten(change.children || []).find((node) => node.kind === 'imposition' && node.refId === imposition.id)!
    expect(impositionNode).toBeTruthy()
    const copyNode = impositionNode.children!.find((node) => node.refId === copy.id)!
    expect(copyNode.kind).toBe('copy')
    expect(copyNode.children?.find((node) => node.refId === plate.id)?.detail.some((detail) => detail.label === '操作履历' && detail.value.includes('报废'))).toBe(true)
    const otherProduct = flatten(buildTraceTree('P-2612-002'))
    expect(otherProduct.some((node) => node.kind === 'copy' && node.refId === copy.id)).toBe(true)
    expect(otherProduct.some((node) => node.kind === 'plate' && node.refId === plate.id)).toBe(false)
  })

  it('拒绝缺色版/重复色版/无效版本或位置；晒版拒绝空集合、串行和重复覆盖，失败不写入', () => {
    expect(() => createFilmImposition('空拼版', [])).toThrow()
    expect(() => createFilmImposition('重复', [layout('ST-2612-0001'), layout('ST-2612-0001')])).toThrow()
    expect(() => createFilmImposition('无版本', [layout('ST-2612-0001', 99)])).toThrow()
    expect(() => createFilmImposition('负坐标', [layout('ST-2612-0001', 1, -1)])).toThrow()
    expect(filmCenterStore.impositions).toHaveLength(0)
    const copy = issueFilmCopies({ productId: 'P-2612-001', styleIds: ['ST-2612-0001'], versionMode: 'ROW' })
    const before = filmCenterStore.plates.length
    for (const ids of [[], ['ST-2612-0101'], ['ST-2612-0001', 'ST-2612-0001']]) expect(() => plateFromCopy(copy.id, ids)).toThrow()
    copy.status = CopyState.SCRAPPED.value
    expect(() => plateFromCopy(copy.id)).toThrow()
    expect(filmCenterStore.plates).toHaveLength(before)
  })
})
