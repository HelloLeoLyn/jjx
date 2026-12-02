import { beforeEach, afterEach, describe, it, expect, vi } from 'vitest'
import { defineComponent, nextTick } from 'vue'
import { mount, flushPromises } from '@vue/test-utils'
import RouteFormDialog from '../RouteFormDialog.vue'
import { productRouteApi } from '@/api/product/routing'
import PrintStyleSelector from '@/components/Selector/PrintStyleSelector.vue'
import PrintPlateDetails from '@/components/printing/PrintPlateDetails.vue'
import { printingSearchApi } from '@/api/engineering/printingSearch'
import { ElMessageBox } from 'element-plus'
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
async function choosePlate(wrapper: ReturnType<typeof mount>, overrides: Record<string, unknown> = {}) {
  const selector = wrapper.findComponent(PrintStyleSelector)
  expect(selector).toBeTruthy()
  selector.vm.$emit('select', { versionId: 3, artworkNo: 'A1', versionNo: 'V2', plateId: 4, plateNo: 'P4', frameNo: 'F1', mesh: 200, availability: true, styleNo: 'A', styleName: '正面文字', inkColor: 'RED', ...overrides })
  await nextTick()
  await flushPromises()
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
describe('印刷工序单行录入与保存', () => {
  it('选中显示网版菲林名称版本样式号，保存重开从详情读回名称而不依赖选择缓存', async () => {
    const w = await open()
    await addPrint(w, '印刷')
    await choosePlate(w, { name: '面板文字' })
    const selectedInput = () => w.findComponent(PrintStyleSelector).find('input').element as HTMLInputElement
    expect(selectedInput().value).toBe('P4 / 面板文字 V2 / A')
    vi.mocked(productRouteApi.getProductRouteInfo).mockImplementation(async () => ({ data: {
      ...clone(stored), items: stored.items.map((item: any) => ({ ...item,
        artworkName: '面板文字', artworkVersionNo: 'V2', defaultPlateNo: 'P4',
      })),
    } }) as any)
    await save(w)
    expect(stored.items[0]).toMatchObject({ artworkVersionId: 3, defaultPlateId: 4 })
    expect(stored.items[0].artworkName).toBeUndefined()
    await w.setProps({ modelValue: false })
    await w.setProps({ routingId: 77, modelValue: true })
    await flushPromises()
    expect(selectedInput().value).toBe('P4 / 面板文字 V2 / A')
    w.findComponent(PrintStyleSelector).vm.$emit('clear')
    await nextTick(); await flushPromises()
    expect(selectedInput().value).toBe('')
  })

  it('实际录入入口按色号查询可用罐，新样式不再带入旧油墨', async () => {
    const w = await open(); await addPrint(w, '印刷')
    await choosePlate(w, { inkNo: '黑色油墨（INK001971）', inkMaterialId: 1982 })
    expect(w.findComponent(InkInput).exists()).toBe(false)
    expect(w.find('input[aria-label="油墨"]').exists()).toBe(false)
    expect(inkBatchApi.list).toHaveBeenCalledWith(expect.objectContaining({ colorNo: 'RED', available: true }))
    await save(w)
    expect(JSON.parse(stored.items[0].customProcessParams)).not.toHaveProperty('inkNo')
    expect(JSON.parse(stored.items[0].customProcessParams)).not.toHaveProperty('inkMaterialId')
    await w.setProps({ modelValue: false }); await w.setProps({ routingId: 77, modelValue: true }); await flushPromises()
    expect(w.text()).toContain('RED 暂无可用油墨罐')
    await choosePlate(w, { plateId: 8, inkNo: '来源已改变', inkMaterialId: 99 })
    await save(w)
    expect(JSON.parse(stored.items[0].customProcessParams)).not.toHaveProperty('inkNo')
    expect(ElMessageBox.confirm).not.toHaveBeenCalled()
  })
  it('换样式不再询问替换油墨，历史记录只读并原样保留', async () => {
    const w = await open(); await addPrint(w, '印刷')
    await choosePlate(w, { inkNo: '默认黑', inkMaterialId: 1982 })
    await save(w)
    stored.items[0].customProcessParams = JSON.stringify({ inkNo: '历史停用墨', inkMaterialId: 1982 })
    await w.setProps({ modelValue: false }); await w.setProps({ routingId: 77, modelValue: true }); await flushPromises()
    expect(w.text()).toContain('历史油墨记录：历史停用墨（只读）')
    await choosePlate(w, { versionId: 5, styleNo: 'B', inkNo: '默认白', inkMaterialId: 1983 })
    await choosePlate(w, { versionId: 6, styleNo: 'C', inkNo: '默认红', inkMaterialId: 1984 })
    await save(w)
    expect(JSON.parse(stored.items[0].printRequirements).styles[0].styleNo).toBe('C')
    expect(JSON.parse(stored.items[0].customProcessParams)).toMatchObject({ inkNo: '历史停用墨', inkMaterialId: 1982 })
    expect(ElMessageBox.confirm).not.toHaveBeenCalled()
  })
  it('印序与色号手改保存重开保留，可用罐跟随有效色号查询', async () => {
    const w = await open(); await addPrint(w, '旧名称'); await choosePlate(w)
    expect(w.findAll('input[type="radio"]')).toHaveLength(0)
    expect(printInput(w).element).toHaveProperty('value', '正面文字')
    expect(w.find('input[aria-label="色号"]').element).toHaveProperty('value', 'RED')
    await printInput(w).setValue('手工印序')
    await w.find('input[aria-label="色号"]').setValue('LOCAL')
    await save(w)
    expect(stored.items[0]).toMatchObject({ processName: '手工印序', artworkVersionId: 3, defaultPlateId: 4 })
    expect(JSON.parse(stored.items[0].printRequirements).styles).toEqual([{ versionId: 3, styleNo: 'A', inkColor: 'LOCAL' }])
    expect(inkBatchApi.list).toHaveBeenCalledWith(expect.objectContaining({ colorNo: 'LOCAL' }))
    expect(stored.items[0]).not.toHaveProperty('_printSourcesJson')
    await w.setProps({ modelValue: false }); await w.setProps({ routingId: 77, modelValue: true }); await flushPromises()
    expect(printInput(w).element).toHaveProperty('value', '手工印序')
    expect(w.find('input[aria-label="色号"]').element).toHaveProperty('value', 'LOCAL')
    expect(w.findComponent(InkInput).exists()).toBe(false)
    await printInput(w).setValue('再次手改'); await save(w)
    expect(productRouteApi.editProductRoute).toHaveBeenCalledWith(77, expect.objectContaining({ items: [expect.objectContaining({ processName: '再次手改' })] }))
  })
  it('相同样式换网版保留手改值，跨菲林改选更新来源并保留固定要求', async () => {
    const w = await open(); await addPrint(w, '原名'); await choosePlate(w)
    await printInput(w).setValue('手改名称')
    w.findComponent(PrintPlateDetails).vm.$emit('update:requirements', JSON.stringify({ meshMin: 100, styles: [{ versionId: 3, styleNo: 'A', inkColor: 'SPECIAL' }] }))
    await nextTick(); await choosePlate(w, { plateId: 8, plateNo: 'P8' }); await save(w)
    expect(stored.items[0].processName).toBe('手改名称')
    expect(JSON.parse(stored.items[0].printRequirements)).toEqual({ meshMin: 100, styles: [{ versionId: 3, styleNo: 'A', inkColor: 'SPECIAL' }] })
    await choosePlate(w, { versionId: 5, styleNo: 'B', styleName: '背面', inkColor: 'BLACK' }); await save(w)
    expect(stored.items[0]).toMatchObject({ artworkVersionId: 5, processName: '背面', defaultPlateId: 4 })
    expect(JSON.parse(stored.items[0].printRequirements)).toEqual({ meshMin: 100, styles: [{ versionId: 5, styleNo: 'B', inkColor: 'BLACK' }] })
  })
  it('清空只解除关联，保留文字、油墨、空色号和固定要求', async () => {
    const w = await open(); await addPrint(w, '原名'); await choosePlate(w)
    await save(w)
    stored.items[0].customProcessParams = JSON.stringify({ inkNo: 'INK-2', inkMaterialId: 99 })
    await w.setProps({ modelValue: false }); await w.setProps({ routingId: 77, modelValue: true }); await flushPromises()
    w.findComponent(PrintPlateDetails).vm.$emit('update:requirements', JSON.stringify({ meshMin: 100, styles: [{ versionId: 3, styleNo: 'A', inkColor: '' }] }))
    await nextTick(); w.findComponent(PrintStyleSelector).vm.$emit('clear'); await nextTick(); await save(w)
    expect(stored.items[0].defaultPlateId).toBeUndefined(); expect(stored.items[0].artworkVersionId).toBeUndefined()
    expect(stored.items[0].processName).toBe('正面文字')
    expect(JSON.parse(stored.items[0].customProcessParams)).toMatchObject({ colorNo: '', inkNo: 'INK-2' })
    expect(JSON.parse(stored.items[0].printRequirements)).toEqual({ meshMin: 100 })
  })
  it('无效网版和无样式候选不会覆盖工序', async () => {
    const w = await open(); await addPrint(w, '原名'); await choosePlate(w)
    await choosePlate(w, { plateId: 88, versionId: 99, availability: false })
    await choosePlate(w, { plateId: 88, styleNo: '' })
    await save(w); expect(stored.items[0]).toMatchObject({ artworkVersionId: 3, defaultPlateId: 4, processName: '正面文字' })
  })
  it('历史多样式重开不裁减，明确改选才变单样式', async () => {
    const w = await open(); await addPrint(w, '历史多样式'); await save(w)
    const requirements = { styles: [{ versionId: 3, styleNo: 'A', inkColor: 'R' }, { versionId: 5, styleNo: 'B', inkColor: 'B' }] }
    stored.items[0].defaultPlateId = 4; stored.items[0].artworkVersionId = 3; stored.items[0].printRequirements = JSON.stringify(requirements)
    await w.setProps({ modelValue: false }); await w.setProps({ routingId: 77, modelValue: true }); await flushPromises(); await save(w)
    expect(JSON.parse(stored.items[0].printRequirements)).toEqual(requirements)
    expect(stored.items[0].processName).toBe('历史多样式')
    await choosePlate(w); await save(w); expect(JSON.parse(stored.items[0].printRequirements).styles).toHaveLength(1)
  })
  it('纯手工录入、关联详情编辑和保存并关闭仍可用', async () => {
    const w = await open(); await addPrint(w, '手工工序')
    await w.find('input[aria-label="色号"]').setValue('C001')
    await save(w); expect(JSON.parse(stored.items[0].customProcessParams)).toMatchObject({ colorNo: 'C001' })
    expect(inkBatchApi.list).toHaveBeenCalledWith(expect.objectContaining({ colorNo: 'C001' }))
    await choosePlate(w); await w.findComponent(PrintPlateDetails).find('button').trigger('click'); await flushPromises()
    await w.find('input[placeholder="目数下限"]').setValue('100'); await save(w, true)
    expect(JSON.parse(stored.items[0].printRequirements).meshMin).toBe(100)
    expect(w.emitted('update:modelValue')?.at(-1)).toEqual([false])
  })
  it.each(['', '   '])('空印序%j不能保存', async name => {
    const w = await open(); await addPrint(w, name); await save(w)
    expect(productRouteApi.addProductRoute).not.toHaveBeenCalled()
  })
})
