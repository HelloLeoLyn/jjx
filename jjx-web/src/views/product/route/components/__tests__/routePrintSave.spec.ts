import { beforeEach, afterEach, describe, it, expect, vi } from 'vitest'
import { defineComponent, nextTick } from 'vue'
import { createPinia } from 'pinia'
import { mount, flushPromises } from '@vue/test-utils'
import RouteFormDialog from '../RouteFormDialog.vue'
import PrintChainSelector from '../PrintChainSelector.vue'
import StyleLoadDialog from '../StyleLoadDialog.vue'
import { productRouteApi } from '@/api/product/routing'
import { printingSearchApi } from '@/api/engineering/printingSearch'
import { ElMessageBox } from 'element-plus'
// 任务码 dev-20261203-020：印刷工序改「网版/菲林/样式」链式单选，接口换 styleChains。
const films = vi.hoisted(() => ({ films: vi.fn(), filmDetail: vi.fn(), filmPlates: vi.fn(), styleChains: vi.fn(), routeFilmStyles: vi.fn() }))
vi.mock('@/api/product/film', () => ({ filmModelApi: films }))
vi.mock('@/api/engineering/colorSample', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/engineering/colorSample')>()
  return { ...actual, colorSampleApi: { list: vi.fn().mockResolvedValue({ data: [] }) } }
})
vi.mock('element-plus', async original => ({ ...await original<typeof import('element-plus')>(),
  ElMessage: { warning: vi.fn(), error: vi.fn(), success: vi.fn() } }))
vi.mock('@/api/engineering/inkBatch', () => ({ inkBatchApi: { list: vi.fn(async () => ({ data: { records: [], total: 0 } })) } }))
vi.mock('@/api/inventory/material', () => ({ materialApi: { search: vi.fn().mockResolvedValue({ data: { records: [] } }) } }))

vi.mock('@/api/engineering/printingSearch', () => ({ printingSearchApi: { search: vi.fn(), plate: vi.fn(async id => ({ data: { plateId: id, plateNo: `P${id}`, frameNo: 'F1', mesh: 200, tensionNCm: 22, availability: true } })) } }))

vi.mock('@/api/product/routing', () => ({
  productRouteApi: {
    getEnabledProcesses: vi.fn(),
    getProductRouteInfo: vi.fn(),
    addProductRoute: vi.fn(),
    editProductRoute: vi.fn(),
  },
}))
vi.mock('@/components/Selector/ProductSelector.vue', () => ({
  default: { name: 'ProductSelector', template: '<div />' },
}))
vi.mock('../RouteRemarkAutocomplete.vue', () => ({
  default: { name: 'RouteRemarkAutocomplete', template: '<div />' },
}))
vi.mock('@/components/print/PrintFieldAutocomplete.vue', () => ({
  default: { name: 'PrintFieldAutocomplete', template: '<div />' },
}))
vi.mock('@/components/product/EngineeringRoutingItem.vue', () => ({
  default: { name: 'EngineeringRoutingItem', template: '<div />' },
}))
vi.mock('@/components/ProcessOperation/index.vue', () => ({
  default: { name: 'ProcessOperation', template: '<div />' },
}))
vi.mock('sortablejs', () => ({ default: { create: vi.fn(() => ({ destroy() {} })) } }))
const Slot = defineComponent({
  template: '<div><slot name="header" /><slot /><slot name="footer" /></div>',
})
const Form = defineComponent({
  setup(_, { expose }) {
    expose({ validate: async () => true, resetFields() {} })
    return {}
  },
  template: '<div><slot /></div>',
})
const clone = (value: any) => JSON.parse(JSON.stringify(value))
let stored: any
const wrappers: ReturnType<typeof mount>[] = []
beforeEach(() => {
  vi.clearAllMocks()
  films.films.mockResolvedValue({ data: { records: [{ filmId: 10, filmNo: 'FL10', name: '设计档案' }] } })
  films.filmDetail.mockResolvedValue({ data: { filmId: 10, filmNo: 'FL10', name: '设计档案', styles: [{ styleId: 20, styleNo: 'ST20', name: '正面', colorNo: 'RED' }] } })
  films.filmPlates.mockResolvedValue({ data: [{ plateId: 40, plateNo: 'P40', frameNo: 'FR40', mesh: 100 }] })
  films.styleChains.mockResolvedValue({ data: { records: [
    { styleId: 20, styleNo: 'ST20', name: '正面', colorNo: 'RED', mesh: 200, status: 'ACTIVE', filmId: 10, filmNo: 'FL10', filmName: '设计档案', designFileId: 5, plateId: 40, plateNo: 'P40', plateStatus: 'RELEASED', plateUsable: true },
    { styleId: 21, styleNo: 'ST21', name: '背面', colorNo: 'BLUE', mesh: 200, status: 'ACTIVE', filmId: 10, filmNo: 'FL10', filmName: '设计档案', plateId: null, plateStatus: null, plateUsable: null },
    { styleId: 22, styleNo: 'ST22', name: '未挂档案', colorNo: 'GREEN', status: 'ACTIVE', filmId: null, plateId: null },
  ] } })
  films.routeFilmStyles.mockResolvedValue({ data: { records: [
    { styleId: 20, styleNo: 'ST20', name: '正面', colorNo: 'RED', mesh: 200, status: 'ACTIVE', effectiveVersionId: 101, effectiveVersionNo: 1, filmId: 10, filmNo: 'FL10', filmName: '设计档案', designFileId: 5 },
    { styleId: 21, styleNo: 'ST21', name: '背面', colorNo: 'BLUE', mesh: 200, status: 'ACTIVE', effectiveVersionId: 102, effectiveVersionNo: 2, filmId: 10, filmNo: 'FL10', filmName: '设计档案' },
    { styleId: 22, styleNo: 'ST22', name: '未挂档案', colorNo: 'GREEN', status: 'ACTIVE', effectiveVersionId: 103, effectiveVersionNo: 1, filmId: null },
  ] } })
  vi.spyOn(ElMessageBox, 'confirm').mockResolvedValue('confirm')
  vi.mocked(printingSearchApi.plate).mockImplementation(async id => ({ data: { plateId: id, plateNo: `P${id}`, frameNo: 'F1', mesh: 200, tensionNCm: 22, availability: true } }) as any)
  stored = null
  vi.mocked(productRouteApi.getEnabledProcesses).mockResolvedValue({ data: [] } as any)
  vi.mocked(productRouteApi.addProductRoute).mockImplementation(async (request) => {
    stored = { ...clone(request), routingId: 77, approveStatus: 0 }
    return { data: clone(stored) } as any
  })
  vi.mocked(productRouteApi.editProductRoute).mockImplementation(async (id, request) => {
    stored = { ...clone(request), routingId: id, approveStatus: 0 }
    return { data: clone(stored) } as any
  })
  vi.mocked(productRouteApi.getProductRouteInfo).mockImplementation(
    async () => ({ data: clone(stored) }) as any
  )
})
afterEach(() => wrappers.splice(0).forEach((wrapper) => wrapper.unmount()))
async function open() {
  const wrapper = mount(RouteFormDialog, {
    props: { modelValue: false },
    global: {
      directives: { loading: {} },
      stubs: { ElDialog: Slot, ElForm: Form, SvgIcon: true },
      plugins: [createPinia()],
    },
  })
  wrappers.push(wrapper)
  await wrapper.setProps({ modelValue: true })
  await flushPromises()
  ;(wrapper.vm as any).handleProductChange(null, {
    productId: 1,
    productCode: 'P1',
    productName: '面板',
  })
  await nextTick()
  const printTab = wrapper.findAll('.el-tabs__item').find((tab) => tab.text().includes('印刷'))
  expect(printTab).toBeTruthy()
  await printTab!.trigger('click')
  await flushPromises()
  return wrapper
}
async function addPrintEmpty(wrapper: ReturnType<typeof mount>) {
  const add = wrapper.findAll('button').find((button) => button.text().includes('添加印刷工序'))!
  await add.trigger('click')
  await nextTick()
  await flushPromises()
}
async function addPrint(wrapper: ReturnType<typeof mount>, name: string) {
  const add = wrapper.findAll('button').find((button) => button.text().includes('添加印刷工序'))!
  await add.trigger('click')
  await nextTick()
  await flushPromises()
  const names = wrapper.findAll('input[placeholder="如：丝印/移印/网印"]')
  expect(names.length).toBeGreaterThan(0)
  await names.at(-1)!.setValue(name)
}
function chainState(wrapper: ReturnType<typeof mount>) {
  return (wrapper.findComponent(PrintChainSelector).vm as any).$.setupState
}
async function chooseChain(wrapper: ReturnType<typeof mount>, styleId = 20) {
  const state = chainState(wrapper)
  await state.search('')
  await nextTick()
  await flushPromises()
  const row = state.options.find((item: any) => item.styleId === styleId)
  expect(row).toBeTruthy()
  state.apply(row)
  await nextTick()
  await flushPromises()
  return state
}
async function save(wrapper: ReturnType<typeof mount>, close = false) {
  // 只取路线表单自身的底部按钮：印刷行里的 ColorCodePicker 会带出隐藏的「保存」按钮。
  const footer = wrapper.find('.dialog-footer')
  const buttons = footer.exists() ? footer.findAll('button') : wrapper.findAll('button')
  const button = buttons.find((button) =>
    close ? button.text() === '保存并关闭' : button.text().replace(/\s/g, '') === '保存'
  )!
  expect(button).toBeTruthy()
  await button.trigger('click')
  await flushPromises()
  await nextTick()
}
const printInput = (wrapper: ReturnType<typeof mount>) =>
  wrapper.find('input[placeholder="如：丝印/移印/网印"]')
describe('印刷链单选与历史回读', () => {
  it('选中「网版/菲林/样式」整条链后只保存一个样式，重开仍显示同一条链', async () => {
    const w = await open(); await addPrint(w, '人工印序')
    const state = await chooseChain(w, 20)
    expect(state.options.find((item: any) => item.styleId === 20).effectiveVersionNo).toBe(1)
    expect(state.selectedVersionNo).toBe(1)
    expect(w.text()).toContain('该行生效版本 V1')
    await save(w)
    expect(stored.items[0]).toMatchObject({ filmId: 10, processName: '人工印序' })
    expect(stored.items[0].defaultPlateId ?? null).toBeNull()
    expect(stored.items[0].artworkVersionId ?? null).toBeNull()
    expect(JSON.parse(stored.items[0].filmStyleJson)).toMatchObject({ filmNo: 'FL10', styles: [{ styleId: 20 }] })
    await w.setProps({ modelValue: false }); await w.setProps({ routingId: 77, modelValue: true }); await flushPromises()
    const selector = w.findComponent(PrintChainSelector)
    expect(selector.props('filmId')).toBe(10)
    // 路线选择器不再带网版必选入参；建议网版仍作为行字段保存，由齐套/开工自动匹配实际网版。
    expect(selector.props('plateId')).toBeUndefined()
    expect(selector.props('plateNo')).toBeUndefined()
    expect(JSON.parse(selector.props('filmStyleJson')! as string).styles[0].styleId).toBe(20)
  })
  it('印序为空时选链带出样式名称，手填印序不被覆盖', async () => {
    const auto = await open(); await addPrintEmpty(auto)
    await chooseChain(auto, 20)
    await save(auto)
    expect(stored.items[0].processName).toBe('正面')
    const manual = await open(); await addPrint(manual, '第一道丝印')
    await chooseChain(manual, 20)
    await save(manual)
    expect(stored.items[0].processName).toBe('第一道丝印')
  })
  it('清空链时清掉自动带出的印序，改手填后按手填保存', async () => {
    const w = await open(); await addPrintEmpty(w)
    const state = await chooseChain(w, 20)
    const editor = w.findComponent({ name: 'RouteItemIconEditor' })
    const row = (editor.vm as any).$.setupState.printRows[0]
    state.clearSelection(); await nextTick()
    expect(row.processName).toBe('')
    row.processName = '手填印序'; await nextTick()
    await save(w)
    expect(stored.items[0].processName).toBe('手填印序')
  })
  it('从样式加载按样式生成多行，已存在样式再次加载被跳过', async () => {
    const w = await open()
    const editor = w.findComponent({ name: 'RouteItemIconEditor' })
    const state = (editor.vm as any).$.setupState
    state.openStyleLoad()
    const dialog = w.findComponent(StyleLoadDialog)
    const dstate = (dialog.vm as any).$.setupState
    await dstate.load()
    dstate.selected = [dstate.options.find((item: any) => item.styleId === 20)]
    dstate.confirm()
    await nextTick(); await flushPromises()
    expect(state.printRows).toHaveLength(1)
    expect(state.printRows[0]).toMatchObject({ processName: '正面', filmId: 10, defaultPlateId: 40 })
    state.openStyleLoad()
    await dstate.load()
    dstate.selected = [dstate.options.find((item: any) => item.styleId === 20)]
    dstate.confirm()
    await nextTick(); await flushPromises()
    expect(state.printRows).toHaveLength(1)
    await save(w)
    expect(stored.items[0]).toMatchObject({ processName: '正面', filmId: 10, defaultPlateId: 40 })
  })
  it('改选另一条链替换成单一样式，保留固定要求与显式空色号', async () => {
    const w = await open(); await addPrint(w, '替换样式')
    const state = await chooseChain(w, 20)
    const editor = w.findComponent({ name: 'RouteItemIconEditor' })
    const row = (editor.vm as any).$.setupState.printRows[0]
    const requirements = JSON.parse(row.printRequirements); requirements.meshMin = 100; requirements.styles[0].inkColor = ''
    row.printRequirements = JSON.stringify(requirements)
    await nextTick()
    state.apply(state.options.find((item: any) => item.styleId === 21))
    await nextTick(); await flushPromises()
    await save(w)
    const saved = JSON.parse(stored.items[0].printRequirements)
    expect(saved.meshMin).toBe(100)
    expect(saved.styles).toHaveLength(1)
    expect(saved.styles[0]).toMatchObject({ styleId: 21, inkColor: 'BLUE' })
    expect(stored.items[0].defaultPlateId ?? null).toBeNull()
  })
  it('未挂档案的样式也可只选样式，保存为 STYLE 快照；草稿未晒版同样可保存', async () => {
    const w = await open(); await addPrint(w, '草稿未晒版')
    const state = chainState(w)
    await state.search('')
    state.apply(state.options.find((item: any) => item.styleId === 22))
    await nextTick(); await flushPromises()
    expect(state.error).toBe('')
    expect(w.findComponent(PrintChainSelector).props('filmId') ?? null).toBeNull()
    await save(w)
    expect(stored.items[0].filmId ?? null).toBeNull()
    expect(stored.items[0].defaultPlateId ?? null).toBeNull()
    expect(JSON.parse(stored.items[0].filmStyleJson)).toMatchObject({
      model: 'STYLE',
      styles: [{ styleId: 22 }],
    })
  })
  it('历史行不改绑时按旧字段保存，改选新链后清除旧身份', async () => {
    stored = { routingId: 77, productId: 1, routingVersion: 'V1', items: [{ itemId: 8, processName: '历史印序', majorCategory: 'PRINT', processCategory: 'PANEL', artworkVersionId: 3, artworkNo: 'A1', artworkVersionNo: 'V2', printRequirements: '{}' }] }
    const w = await open(); await w.setProps({ modelValue: false }); await w.setProps({ routingId: 77, modelValue: true }); await flushPromises()
    expect(w.findComponent(PrintChainSelector).props('legacyLabel')).toContain('A1')
    await save(w); expect(stored.items[0].artworkVersionId).toBe(3)
    await chooseChain(w, 20); await save(w)
    expect(stored.items[0]).toMatchObject({ filmId: 10 })
    expect(stored.items[0].artworkVersionId ?? null).toBeNull()
  })
  it('清空新绑定保留人工名称、色号与固定要求，不回退成旧版本', async () => {
    const w = await open(); await addPrint(w, '保留名称')
    const state = await chooseChain(w, 20)
    state.clearSelection(); await nextTick()
    await save(w)
    expect(stored.items[0]).toMatchObject({ filmId: null, processName: '保留名称' })
    expect(stored.items[0].artworkVersionId ?? null).toBeNull()
    expect(JSON.parse(stored.items[0].customProcessParams).colorNo).toBe('RED')
  })
  it('链查询失败不改变工序绑定，保存失败保留表单', async () => {
    const w = await open(); await addPrint(w, '失败保留')
    await chooseChain(w, 20)
    films.routeFilmStyles.mockRejectedValueOnce(new Error('样式查询失败'))
    const state = chainState(w)
    await state.search('')
    expect(w.findComponent(PrintChainSelector).props('filmId')).toBe(10)
    vi.mocked(productRouteApi.addProductRoute).mockRejectedValueOnce(new Error('保存失败'))
    await save(w); expect(printInput(w).element.value).toBe('失败保留')
  })
})
