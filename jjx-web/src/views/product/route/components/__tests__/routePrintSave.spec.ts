import { beforeEach, afterEach, describe, it, expect, vi } from 'vitest'
import { defineComponent, nextTick } from 'vue'
import { mount, flushPromises } from '@vue/test-utils'
import RouteFormDialog from '../RouteFormDialog.vue'
import { productRouteApi } from '@/api/product/routing'
import FilmBindingSelector from '@/components/printing/FilmBindingSelector.vue'
import PrintPlateDetails from '@/components/printing/PrintPlateDetails.vue'
import { printingSearchApi } from '@/api/engineering/printingSearch'
import { ElMessageBox } from 'element-plus'
const films = vi.hoisted(() => ({ films: vi.fn(), filmDetail: vi.fn(), filmPlates: vi.fn() }))
vi.mock('@/api/product/film', () => ({ filmModelApi: films }))
vi.mock('element-plus', async original => ({ ...await original<typeof import('element-plus')>(),
  ElMessage: { warning: vi.fn(), error: vi.fn(), success: vi.fn() } }))
import InkInput from '@/components/printing/InkInput.vue'
import { inkBatchApi } from '@/api/engineering/inkBatch'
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
  films.filmDetail.mockResolvedValue({ data: { filmId: 10, filmNo: 'FL10', name: '设计档案', styles: [{ styleId: 20, styleNo: 'ST20', name: '正面', colorNo: 'RED' }, { styleId: 21, styleNo: 'ST21', name: '背面', colorNo: 'BLUE' }] } })
  films.filmPlates.mockResolvedValue({ data: [{ plateId: 40, plateNo: 'P40', frameNo: 'FR40', mesh: 100 }] })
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
    global: { directives: { loading: {} }, stubs: { ElDialog: Slot, ElForm: Form, SvgIcon: true } },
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
async function addPrint(wrapper: ReturnType<typeof mount>, name: string) {
  const add = wrapper.findAll('button').find((button) => button.text().includes('添加印刷工序'))!
  await add.trigger('click')
  await nextTick()
  await flushPromises()
  const names = wrapper.findAll('input[placeholder="如：丝印/移印/网印"]')
  expect(names.length).toBeGreaterThan(0)
  await names.at(-1)!.setValue(name)
}
async function chooseFilm(wrapper: ReturnType<typeof mount>, selected = [20]) {
  const selector = wrapper.findComponent(FilmBindingSelector)
  const state = (selector.vm as any).$.setupState
  await state.chooseFilm(10); await nextTick(); await flushPromises()
  state.selected = selected; state.publish(); await nextTick(); await flushPromises()
  return state
}
async function save(wrapper: ReturnType<typeof mount>, close = false) {
  const button = wrapper
    .findAll('button')
    .find((button) =>
      close ? button.text() === '保存并关闭' : button.text().replace(/\s/g, '') === '保存'
    )!
  expect(button).toBeTruthy()
  await button.trigger('click')
  await flushPromises()
  await nextTick()
}
const printInput = (wrapper: ReturnType<typeof mount>) =>
  wrapper.find('input[placeholder="如：丝印/移印/网印"]')
describe('新档案样式绑定与历史回读', () => {
  it('通过真实选择组件保存并重开，保留档案与样式快照且不写旧版本', async () => {
    const w = await open(); await addPrint(w, '人工印序')
    await chooseFilm(w)
    await save(w)
    expect(stored.items[0]).toMatchObject({ filmId: 10, processName: '人工印序' })
    expect(stored.items[0].artworkVersionId ?? null).toBeNull()
    expect(JSON.parse(stored.items[0].filmStyleJson)).toMatchObject({ filmNo: 'FL10', styles: [{ styleId: 20 }] })
    await w.setProps({ modelValue: false }); await w.setProps({ routingId: 77, modelValue: true }); await flushPromises()
    const selector = w.findComponent(FilmBindingSelector)
    expect(selector.props('filmId')).toBe(10)
    expect(JSON.parse(selector.props('filmStyleJson')! as string).styles[0].styleId).toBe(20)
  })
  it('多样式选择与显式空色号保存后仍保留，固定要求不被替换', async () => {
    const w = await open(); await addPrint(w, '多样式')
    const selector = await chooseFilm(w, [20, 21])
    const editor = w.findComponent({ name: 'RouteItemIconEditor' })
    const row = (editor.vm as any).$.setupState.printRows[0]
    const requirements = JSON.parse(row.printRequirements); requirements.meshMin = 100; requirements.styles[0].inkColor = ''
    row.printRequirements = JSON.stringify(requirements)
    await nextTick(); selector.publish(); await nextTick(); await save(w)
    const saved = JSON.parse(stored.items[0].printRequirements)
    expect(saved.meshMin).toBe(100); expect(saved.styles).toHaveLength(2); expect(saved.styles[0].inkColor).toBe('')
  })
  it('历史行不改绑时按旧字段保存，改选新档案后清除旧身份', async () => {
    stored = { routingId: 77, productId: 1, routingVersion: 'V1', items: [{ itemId: 8, processName: '历史印序', majorCategory: 'PRINT', processCategory: 'PANEL', artworkVersionId: 3, artworkNo: 'A1', artworkVersionNo: 'V2', printRequirements: '{}' }] }
    const w = await open(); await w.setProps({ modelValue: false }); await w.setProps({ routingId: 77, modelValue: true }); await flushPromises()
    expect(w.findComponent(FilmBindingSelector).props('legacyLabel')).toContain('A1')
    await save(w); expect(stored.items[0].artworkVersionId).toBe(3)
    await chooseFilm(w); await save(w)
    expect(stored.items[0]).toMatchObject({ filmId: 10 })
    expect(stored.items[0].artworkVersionId ?? null).toBeNull()
  })
  it('清空新绑定保留人工名称、色号与固定要求，不回退成旧版本', async () => {
    const w = await open(); await addPrint(w, '保留名称'); const selector = await chooseFilm(w)
    await selector.chooseFilm(null); await nextTick(); await save(w)
    expect(stored.items[0]).toMatchObject({ filmId: null, processName: '保留名称' })
    expect(stored.items[0].artworkVersionId ?? null).toBeNull()
    expect(JSON.parse(stored.items[0].customProcessParams).colorNo).toBe('RED')
  })
  it('档案读取失败不改变工序绑定，保存失败保留表单', async () => {
    const w = await open(); await addPrint(w, '失败保留'); await chooseFilm(w)
    films.filmDetail.mockRejectedValueOnce(new Error('档案读取失败'))
    const selector = (w.findComponent(FilmBindingSelector).vm as any).$.setupState
    await selector.chooseFilm(11)
    expect(w.findComponent(FilmBindingSelector).props('filmId')).toBe(10)
    vi.mocked(productRouteApi.addProductRoute).mockRejectedValueOnce(new Error('保存失败'))
    await save(w); expect(printInput(w).element.value).toBe('失败保留')
  })
})
