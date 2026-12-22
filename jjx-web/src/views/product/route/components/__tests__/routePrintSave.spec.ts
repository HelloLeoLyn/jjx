import { beforeEach, afterEach, describe, it, expect, vi } from 'vitest'
import { defineComponent, nextTick } from 'vue'
import { createPinia } from 'pinia'
import { mount, flushPromises } from '@vue/test-utils'
import RouteFormDialog from '../RouteFormDialog.vue'
import FilmStylePickerDialog from '@/views/film-center/components/FilmStylePickerDialog.vue'
import { productRouteApi } from '@/api/product/routing'
import { printingSearchApi } from '@/api/engineering/printingSearch'
import { ElMessageBox } from 'element-plus'
// 任务码 dev-20261203-020：印刷工序改「网版/菲林/样式」链式单选，接口换 styleChains。
const films = vi.hoisted(() => ({
  films: vi.fn(),
  filmDetail: vi.fn(),
  filmPlates: vi.fn(),
  styleChains: vi.fn(),
  routeFilmStyles: vi.fn(),
  styleDetail: vi.fn(),
  styleLibrary: vi.fn(),
}))
vi.mock('@/api/product/film', () => ({ filmModelApi: films }))
vi.mock('@/api/engineering/colorSample', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/engineering/colorSample')>()
  return { ...actual, colorSampleApi: { list: vi.fn().mockResolvedValue({ data: [] }) } }
})
vi.mock('element-plus', async (original) => ({
  ...(await original<typeof import('element-plus')>()),
  ElMessage: { warning: vi.fn(), error: vi.fn(), success: vi.fn() },
}))
vi.mock('@/api/engineering/inkBatch', () => ({
  inkBatchApi: { list: vi.fn(async () => ({ data: { records: [], total: 0 } })) },
}))
vi.mock('@/api/inventory/material', () => ({
  materialApi: { search: vi.fn().mockResolvedValue({ data: { records: [] } }) },
}))

vi.mock('@/api/engineering/printingSearch', () => ({
  printingSearchApi: {
    search: vi.fn(),
    plate: vi.fn(async (id) => ({
      data: {
        plateId: id,
        plateNo: `P${id}`,
        frameNo: 'F1',
        mesh: 200,
        tensionNCm: 22,
        availability: true,
      },
    })),
  },
}))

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
  films.films.mockResolvedValue({
    data: { records: [{ filmId: 10, filmNo: 'FL10', name: '设计档案' }] },
  })
  films.filmDetail.mockResolvedValue({
    data: {
      filmId: 10,
      filmNo: 'FL10',
      name: '设计档案',
      styles: [{ styleId: 20, styleNo: 'ST20', name: '正面', colorNo: 'RED' }],
    },
  })
  films.filmPlates.mockResolvedValue({
    data: [{ plateId: 40, plateNo: 'P40', frameNo: 'FR40', mesh: 100 }],
  })
  films.styleChains.mockResolvedValue({
    data: {
      records: [
        {
          styleId: 20,
          styleNo: 'ST20',
          name: '正面',
          colorNo: 'RED',
          mesh: 200,
          status: 'ACTIVE',
          filmId: 10,
          filmNo: 'FL10',
          filmName: '设计档案',
          designFileId: 5,
          plateId: 40,
          plateNo: 'P40',
          plateStatus: 'RELEASED',
          plateUsable: true,
        },
        {
          styleId: 21,
          styleNo: 'ST21',
          name: '背面',
          colorNo: 'BLUE',
          mesh: 200,
          status: 'ACTIVE',
          filmId: 10,
          filmNo: 'FL10',
          filmName: '设计档案',
          plateId: null,
          plateStatus: null,
          plateUsable: null,
        },
        {
          styleId: 22,
          styleNo: 'ST22',
          name: '未挂档案',
          colorNo: 'GREEN',
          status: 'ACTIVE',
          filmId: null,
          plateId: null,
        },
      ],
    },
  })
  films.routeFilmStyles.mockResolvedValue({
    data: {
      records: [
        {
          styleId: 20,
          styleNo: 'ST20',
          name: '正面',
          colorNo: 'RED',
          mesh: 200,
          status: 'ACTIVE',
          effectiveVersionId: 101,
          effectiveVersionNo: 1,
          filmId: 10,
          filmNo: 'FL10',
          filmName: '设计档案',
          designFileId: 5,
        },
        {
          styleId: 21,
          styleNo: 'ST21',
          name: '背面',
          colorNo: 'BLUE',
          mesh: 200,
          status: 'ACTIVE',
          effectiveVersionId: 102,
          effectiveVersionNo: 2,
          filmId: 10,
          filmNo: 'FL10',
          filmName: '设计档案',
        },
        {
          styleId: 22,
          styleNo: 'ST22',
          name: '未挂档案',
          colorNo: 'GREEN',
          status: 'ACTIVE',
          effectiveVersionId: 103,
          effectiveVersionNo: 1,
          filmId: null,
        },
      ],
    },
  })
  vi.spyOn(ElMessageBox, 'confirm').mockResolvedValue('confirm')
  vi.mocked(printingSearchApi.plate).mockImplementation(
    async (id) =>
      ({
        data: {
          plateId: id,
          plateNo: `P${id}`,
          frameNo: 'F1',
          mesh: 200,
          tensionNCm: 22,
          availability: true,
        },
      }) as any
  )
  films.styleLibrary.mockResolvedValue({ data: { records: [], total: 0 } })
  films.styleDetail.mockResolvedValue({ data: { imageFileId: null } })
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
async function addPrint(wrapper: ReturnType<typeof mount>, name: string) {
  const add = wrapper.findAll('button').find((button) => button.text().includes('新增印刷工序'))!
  await add.trigger('click')
  await nextTick()
  await flushPromises()
  const names = wrapper.findAll('input[placeholder="如：丝印/移印/网印"]')
  expect(names.length).toBeGreaterThan(0)
  await names.at(-1)!.setValue(name)
}
function editorState(wrapper: ReturnType<typeof mount>): any {
  return (wrapper.findComponent({ name: 'RouteItemIconEditor' }).vm as any).$.setupState
}
async function addFromLibrary(wrapper: ReturnType<typeof mount>, styleId = 20) {
  const records = (await films.routeFilmStyles()).data.records
  const style = records.find((row: any) => row.styleId === styleId)
  expect(style).toBeTruthy()
  const add = wrapper.findAll('button').find((button) => button.text() === '从产品色版添加')!
  await add.trigger('click')
  await flushPromises()
  await nextTick()
  const picker = wrapper.findComponent(FilmStylePickerDialog)
  expect(picker.exists()).toBe(true)
  picker.vm.$emit('pick', [{ ...style, productId: 1 }])
  await flushPromises()
  await nextTick()
  await flushPromises()
  return editorState(wrapper)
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
describe('路线印刷新增/修改保存与引用回读', () => {
  it('从产品色版添加的关联行完整保存，重开仍只读展示同一色版及版本', async () => {
    const w = await open()
    await addFromLibrary(w)
    expect(w.text()).toContain('生效 V1')
    await save(w)
    expect(stored.items[0]).toMatchObject({ filmId: 10, processName: '正面' })
    expect(JSON.parse(stored.items[0].filmStyleJson).styles[0].styleId).toBe(20)
    await w.setProps({ modelValue: false })
    await w.setProps({ routingId: 77, modelValue: true })
    await flushPromises()
    const linked = w.find('.print-linked-content')
    expect(linked.exists()).toBe(true)
    expect(linked.text()).toContain('ST20 正面')
    expect(w.find('input[placeholder="如：丝印/移印/网印"]').exists()).toBe(false)
  })
  it('从产品色版添加带出色版名称，手工行不关联仍可保存草稿', async () => {
    const w = await open()
    await addFromLibrary(w)
    await save(w)
    expect(stored.items[0].processName).toBe('正面')
    const manual = await open()
    await addPrint(manual, '手工工序')
    await save(manual)
    expect(stored.items[0].filmId ?? null).toBeNull()
    expect(stored.items[0].processName).toBe('手工工序')
  })
  it('关联行不提供更换/解除，仅能删除后重新从产品色版添加', async () => {
    const w = await open()
    await addFromLibrary(w, 20)
    const state = editorState(w)
    const areaText = w.find('.print-area').text()
    expect(areaText).not.toContain('更换')
    expect(areaText).not.toContain('解除')
    await state.removePrintRow(state.printRows[0])
    await flushPromises()
    await nextTick()
    expect(state.printRows).toHaveLength(0)
    await addFromLibrary(w, 21)
    await save(w)
    expect(JSON.parse(stored.items[0].filmStyleJson).styles[0].styleId).toBe(21)
    expect(stored.items[0].processName).toBe('背面')
  })
  it('批量添加色版带出完整字段，已添加色版跳过', async () => {
    const w = await open()
    const state = editorState(w)
    const style = { ...(await films.routeFilmStyles()).data.records[0], productId: 1 }
    await state.onStyleLibraryPick([style])
    await state.onStyleLibraryPick([style])
    await flushPromises()
    expect(state.printRows).toHaveLength(1)
    await save(w)
    expect(stored.items[0]).toMatchObject({ processName: '正面', filmId: 10 })
    expect(JSON.parse(stored.items[0].customProcessParams)).toMatchObject({
      mesh: 200,
      effectiveVersionNo: 1,
      styleSource: 'STYLE_LIBRARY',
    })
  })
  it('保存保留关联行工时、备注和固定要求；查看关联资料不改历史固定要求', async () => {
    const w = await open()
    await addFromLibrary(w, 20)
    const state = editorState(w)
    const row = state.printRows[0]
    row.printRequirements = JSON.stringify({
      meshMin: 100,
      tensionMin: 20,
      styles: [{ styleId: 20, inkColor: 'RED' }],
    })
    row.customLaborHours = 1.2
    row.customMachineHours = 2.5
    row.remark = '保留备注'
    await nextTick()
    const before = row.printRequirements
    await state.openPrintDetails(row)
    await flushPromises()
    expect(row.printRequirements).toBe(before)
    await save(w)
    expect(JSON.parse(stored.items[0].printRequirements)).toMatchObject({
      meshMin: 100,
      tensionMin: 20,
      styles: [{ styleId: 20, inkColor: 'RED' }],
    })
    expect(stored.items[0]).toMatchObject({
      customLaborHours: 1.2,
      customMachineHours: 2.5,
      remark: '保留备注',
    })
  })
  it('无档案但有生效版本的色版可保存STYLE绑定，不增加实体网版必选', async () => {
    const w = await open()
    await addFromLibrary(w, 22)
    await save(w)
    expect(stored.items[0].filmId ?? null).toBeNull()
    expect(stored.items[0].defaultPlateId ?? null).toBeNull()
    expect(JSON.parse(stored.items[0].filmStyleJson)).toMatchObject({
      model: 'STYLE',
      styles: [{ styleId: 22 }],
    })
  })
  it('旧历史绑定不改时保留字段，界面不提供重新关联入口', async () => {
    stored = {
      routingId: 77,
      productId: 1,
      routingVersion: 'V1',
      items: [
        {
          itemId: 8,
          processName: '历史印序',
          majorCategory: 'PRINT',
          processCategory: 'PANEL',
          artworkVersionId: 3,
          artworkNo: 'A1',
          artworkVersionNo: 'V2',
          printRequirements: '{}',
        },
      ],
    }
    const w = await open()
    await w.setProps({ modelValue: false })
    await w.setProps({ routingId: 77, modelValue: true })
    await flushPromises()
    expect(w.text()).not.toContain('历史绑定：A1')
    expect(w.find('.print-area').text()).not.toContain('更换')
    expect(w.find('.print-area').text()).not.toContain('解除')
    const state = editorState(w)
    expect(state.printRows[0].artworkNo).toBe('A1')
    expect(state.printRows[0].artworkVersionNo).toBe('V2')
    await save(w)
    expect(stored.items[0].artworkVersionId).toBe(3)
  })
  it('保存失败保留表单，空名称校验定位印刷行', async () => {
    const w = await open()
    await addPrint(w, '失败保留')
    vi.mocked(productRouteApi.addProductRoute).mockRejectedValueOnce(new Error('保存失败'))
    await save(w)
    expect(printInput(w).element.value).toBe('失败保留')
    await printInput(w).setValue('')
    await save(w)
    expect(productRouteApi.addProductRoute).toHaveBeenCalledTimes(1)
    expect(w.text()).toContain('请填写印刷名称')
    expect(w.find('.print-focused-row').exists()).toBe(true)
  })
  it('未保存印刷行的临时图片随路线保存提交 imageFileId 与草稿键', async () => {
    const w = await open()
    const state = editorState(w)
    state.addPrintRow()
    await nextTick()
    const row = state.printRows[0]
    row.processName = '先传图'
    row.filmStyleJson = JSON.stringify({
      model: 'ROUTE_DRAFT',
      styles: [
        {
          styleId: 0,
          revision: 0,
          imageFileId: 91,
          draftKey: 'route-key-000000000001',
        },
      ],
    })
    await save(w)
    expect(JSON.parse(stored.items[0].filmStyleJson)).toMatchObject({
      model: 'ROUTE_DRAFT',
      styles: [
        {
          styleId: 0,
          imageFileId: 91,
          draftKey: 'route-key-000000000001',
        },
      ],
    })
  })
})
