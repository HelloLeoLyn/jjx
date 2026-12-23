import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import Copies from '../copies/index.vue'
import Plates from '../plates/index.vue'
import { filmCenterStore } from '../mock'
const nav = vi.hoisted(() => ({ route: { path: '', query: {} as Record<string, any> }, push: vi.fn(), replace: vi.fn() }))
vi.mock('vue-router', async () => {
 const { reactive } = await import('vue'); nav.route = reactive(nav.route)
 return { useRoute: () => nav.route, useRouter: () => ({ push: nav.push, replace: nav.replace }), createRouter: () => ({ push: vi.fn(), replace: vi.fn(), beforeEach: vi.fn(), afterEach: vi.fn(), onError: vi.fn() }), createWebHistory: () => ({}) }
})
const api = vi.hoisted(() => ({ products: vi.fn(), copies: vi.fn(), plates: vi.fn(), frames: vi.fn() }))
vi.mock('@/api/product', async original => ({ ...(await original<any>()), listProductPage: api.products }))
vi.mock('@/api/product/film', async original => { const actual = await original<any>(); return { ...actual, filmModelApi: { ...actual.filmModelApi, copies: api.copies, plates: api.plates } } })
vi.mock('@/api/engineering/resource', async original => { const actual = await original<any>(); return { ...actual, engineeringResourceApi: { ...actual.engineeringResourceApi, listPrintFrames: api.frames } } })
const wrappers: any[] = []
const global = { directives: { hasPermi: {} }, stubs: {
 ElDrawer: true, AppDialog: true,
 ElPagination: { name: 'ElPagination', props: ['currentPage', 'pageSize', 'total'], emits: ['current-change', 'size-change'], template: '<div><span>总计{{total}}</span><button @click="$emit(\'current-change\', currentPage + 1)">翻页</button><button @click="$emit(\'size-change\', 50)">每页50</button></div>' },
} }
function copy(id = 1) { return { copyId: id, copyNo: `CP${id}`, status: 'AVAILABLE', revision: 0, covers: [{ styleId: 11, styleNo: 'ST11', productId: 2 }] } }
function plate(id = 1) { return { plateId: id, plateNo: `PL${id}`, frameId: 1, status: 'RELEASED', revision: 0, sourcesJson: JSON.stringify([{ copyId: 1, copyNo: 'CP1', styles: [{ styleId: 11, styleNo: 'ST11', productId: 2 }] }]) } }
function state(w: any) { return w.vm.$.setupState }
function mountPage(kind: 'copies' | 'plates') { nav.route.path = `/film-center/${kind}`; const w = mount(kind === 'copies' ? Copies : Plates, { global }); wrappers.push(w); return w }
async function click(w: any, label: string) { await w.findAll('button').filter((b:any) => b.text() === label).at(-1)!.trigger('click'); await flushPromises() }
beforeEach(() => {
 vi.clearAllMocks(); nav.route.query = {}; filmCenterStore.ui.focusProductId = '2'; filmCenterStore.ui.pendingIssueStyleId = ''
 nav.replace.mockImplementation(async (target:any) => { nav.route.query = target.query })
 api.products.mockResolvedValue({ data: { records: [{ productId: 1, productCode: 'P1', productName: '产品一' }, { productId: 2, productCode: 'P2', productName: '产品二' }] } })
 api.copies.mockResolvedValue({ data: { records: [copy()], total: 235 } })
 api.plates.mockResolvedValue({ data: { records: [plate()], total: 235 } })
 api.frames.mockResolvedValue({ data: { records: [], total: 0 } })
})
afterEach(() => wrappers.splice(0).forEach(w => w.unmount()))
describe.each(['copies', 'plates'] as const)('%s默认产品和后端分页', kind => {
 const request = () => kind === 'copies' ? api.copies : api.plates
 const row = () => kind === 'copies' ? copy() : plate()
 const setProduct = (s:any, id:number) => { if (kind === 'copies') s.productFilter = id; else s.selectedProductId = id }
 const product = (s:any) => kind === 'copies' ? s.productFilter : s.selectedProductId
 const search = (s:any) => kind === 'copies' ? s.searchCopies() : s.searchPlates()
 it('菜单进入忽略共享产品，显示全量总数，翻页及修改页大小提交服务器', async () => {
  const w = mountPage(kind); await flushPromises(); const s = state(w)
  expect(product(s)).toBe(''); expect(request()).toHaveBeenLastCalledWith(expect.objectContaining({ productId: undefined, pageNum: 1, pageSize: 20 }))
  expect(w.text()).toContain('235'); expect(w.findAllComponents({ name: 'ElPagination' }).find(component => component.props('total') === 235)!.props('total')).toBe(235)
  await click(w, '翻页'); expect(request()).toHaveBeenLastCalledWith(expect.objectContaining({ pageNum: 2, pageSize: 20 }))
  await click(w, '每页50'); expect(request()).toHaveBeenLastCalledWith(expect.objectContaining({ pageNum: 1, pageSize: 50 }))
 })
 it('显式产品联查生效，筛选回第一页，重置清除URL且不再继承共享产品', async () => {
  nav.route.query = { productId: '2', tab: 'plates' }; const w = mountPage(kind); await flushPromises(); const s = state(w)
  expect(product(s)).toBe(2); expect(request()).toHaveBeenLastCalledWith(expect.objectContaining({ productId: 2 }))
  await click(w, '翻页'); s.keyword = 'ST11'; s.statusFilter = kind === 'copies' ? 'AVAILABLE' : 'RELEASED'
  await search(s); expect(request()).toHaveBeenLastCalledWith(expect.objectContaining({ productId: 2, keyword: 'ST11', status: s.statusFilter, pageNum: 1 }))
  await s.reset(); await flushPromises(); expect(product(s)).toBe(''); expect(s.keyword).toBe(''); expect(s.statusFilter).toBe('')
  expect(nav.route.query).toEqual({ tab: 'plates' }); expect(request()).toHaveBeenLastCalledWith(expect.objectContaining({ productId: undefined, keyword: undefined, status: undefined, pageNum: 1 }))
  expect(filmCenterStore.ui.focusProductId).toBe('2')
 })
 it('菜单返回清除手选产品，旧响应不能覆盖新条件', async () => {
  const w = mountPage(kind); await flushPromises(); const s = state(w)
  setProduct(s, 2); await search(s); nav.route.path = '/home'; await flushPromises(); nav.route.path = `/film-center/${kind}`; await flushPromises()
  expect(product(s)).toBe('')
  let resolve!: (v:any) => void
  request().mockImplementationOnce(() => new Promise(done => { resolve = done })); const old = search(s)
  setProduct(s, 2); request().mockResolvedValueOnce({ data: { records: [row()], total: 1 } }); await search(s)
  resolve({ data: { records: [], total: 0 } }); await old; await flushPromises()
  expect(s.filtered).toHaveLength(1); expect(kind === 'copies' ? s.copiesTotal : s.platesTotal).toBe(1)
 })
 it('末页记录减少后自动回到有效页，失败不保留旧总数', async () => {
  const w = mountPage(kind); await flushPromises(); const s = state(w)
  request().mockResolvedValueOnce({ data: { records: [], total: 21 } }).mockResolvedValueOnce({ data: { records: [row()], total: 21 } })
  s.changePage(12); await flushPromises(); expect(s.pageNum).toBe(2); expect(request()).toHaveBeenLastCalledWith(expect.objectContaining({ pageNum: 2 }))
  request().mockRejectedValueOnce(new Error('列表暂不可用')); await search(s)
  expect(s.filtered).toHaveLength(0); expect(kind === 'copies' ? s.copiesTotal : s.platesTotal).toBe(0)
  request().mockResolvedValue({ data: { records: [], total: 21 } }); const calls = request().mock.calls.length
  s.changePage(2); await flushPromises(); expect(request().mock.calls.length).toBe(calls + 1)
 })
})
