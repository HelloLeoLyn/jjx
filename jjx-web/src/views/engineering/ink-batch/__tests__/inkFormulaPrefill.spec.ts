import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, shallowMount } from '@vue/test-utils'
import { nextTick } from 'vue'
import InkBatchPage from '../index.vue'

const mocks = vi.hoisted(() => ({
  route: { query: {} as Record<string, string> },
  router: { push: vi.fn(), replace: vi.fn() },
  samples: vi.fn(), list: vi.fn(), detail: vi.fn(), create: vi.fn(), update: vi.fn(), cancel: vi.fn(),
  locations: vi.fn(), styles: vi.fn(), productInfo: vi.fn(),
  rawStock: vi.fn(),
  mixCreate: vi.fn(),
  openLines: vi.fn(),
  prompt: vi.fn(),
  confirm: vi.fn(),
  enabled: vi.fn(),
  lastBatch: vi.fn(),
  message: { warning: vi.fn(), error: vi.fn(), success: vi.fn(), info: vi.fn() },
}))
vi.mock('vue-router', async original => ({ ...(await original<typeof import('vue-router')>()), useRoute: () => mocks.route, useRouter: () => mocks.router }))
vi.mock('@/store/modules/user', () => ({ useUserStore: () => ({ hasPermission: () => true, nickName: '张三', userName: 'zhangsan' }) }))
vi.mock('@/api/engineering/colorSample', () => ({ colorSampleApi: { list: mocks.samples } }))
vi.mock('@/api/engineering/inkBatch', () => ({ inkBatchApi: { list: mocks.list, detail: mocks.detail, create: mocks.create, update: mocks.update, cancel: mocks.cancel, locations: mocks.locations, rawStock: mocks.rawStock } }))
vi.mock('@/api/engineering/inkDemand', () => ({ inkDemandApi: { mixCreate: mocks.mixCreate, openLines: mocks.openLines } }))
vi.mock('@/api/engineering/inkFormula', () => ({ inkFormulaApi: { enabled: mocks.enabled, lastBatch: mocks.lastBatch } }))
vi.mock('@/api/inventory/material', () => ({ materialApi: { search: vi.fn() } }))
vi.mock('@/api/product/film', () => ({ filmModelApi: { styles: mocks.styles } }))
vi.mock('@/api/product', () => ({ productApi: { info: mocks.productInfo } }))
vi.mock('@/components/Selector/ProductSelector.vue', () => ({ default: { template: '<div/>' } }))
vi.mock('@/components/printing/ColorCodePicker.vue', () => ({ default: { name: 'ColorCodePicker', props: ['modelValue'], emits: ['update:modelValue', 'pick'], template: '<div class="test-color-picker"/>' } }))
vi.mock('element-plus', async original => ({
  ...(await original<typeof import('element-plus')>()),
  ElMessage: mocks.message,
  ElMessageBox: { prompt: mocks.prompt, confirm: mocks.confirm },
}))
const wrappers: ReturnType<typeof shallowMount>[] = []
function render() {
  const w = shallowMount(InkBatchPage, {
    global: {
      renderStubDefaultSlot: true,
      directives: { loading: () => {} },
      stubs: {
        ElDialog: { props: ['modelValue'], emits: ['closed'], template: '<section v-if="modelValue" data-dialog><slot/><slot name="footer"/></section>' },
        ElCard: { template: '<article><slot name="header"/><slot/></article>' },
        ElFormItem: { props: ['label'], template: '<label :data-field="label"><slot/></label>' },
        ElInput: { props: ['modelValue', 'disabled'], emits: ['update:modelValue'], template: '<input :value="modelValue" :disabled="disabled" @input="$emit(\'update:modelValue\', $event.target.value)" />' },
        ElButton: { emits: ['click'], template: '<button @click="$emit(\'click\')"><slot/></button>' },
        ElTableColumn: { template: '<span/>' },
      },
    },
  })
  wrappers.push(w)
  return w
}
const state = (w: ReturnType<typeof shallowMount>) => (w.vm as any).$.setupState
const formula = (overrides: Record<string, unknown> = {}) => ({
  formulaId: 1, colorNo: 'RAL 2005', name: '标准RAL2005', status: 1, totalGrams: 100,
  lines: [
    { materialId: 11, materialName: '黄基墨', grams: 60 },
    { materialId: 12, materialName: '白基墨', grams: 40 },
  ],
  ...overrides,
})
beforeEach(() => {
  vi.clearAllMocks()
  mocks.route.query = {}
  mocks.samples.mockReset().mockResolvedValue({ data: [] })
  mocks.list.mockReset().mockResolvedValue({ data: { records: [], total: 0 } })
  mocks.rawStock.mockReset().mockResolvedValue({ data: [] })
  mocks.locations.mockReset().mockResolvedValue({ data: [] })
  mocks.confirm.mockReset()
  mocks.enabled.mockReset()
  mocks.lastBatch.mockReset()
  mocks.message.warning.mockReset()
  mocks.message.error.mockReset()
  mocks.message.success.mockReset()
  mocks.message.info.mockReset()
})
afterEach(() => wrappers.splice(0).forEach(w => w.unmount()))

describe('油墨调配页标准配方与上一罐带出', () => {
  it('选好色号后显示「按标准配方带出」「复制上一罐」入口', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    await s.open()
    expect(w.findAll('button').map(button => button.text())).not.toContain('按标准配方带出')
    s.form.colorNo = 'RAL 2005'
    await nextTick()
    const labels = w.findAll('button').map(button => button.text())
    expect(labels).toContain('按标准配方带出')
    expect(labels).toContain('复制上一罐')
  })

  it('按计划调墨量 ÷ 标准总重等比换算带出原料，计划为空时按标准原量', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    await s.open()
    s.form.colorNo = 'RAL 2005'
    mocks.enabled.mockResolvedValue({
      data: { colorNo: 'RAL 2005', formula: formula(), enabledCount: 1, disabledCount: 0, selection: 'SINGLE' },
    })

    s.form.plannedGrams = 200
    await s.applyStandardFormula()
    await flushPromises()
    expect(mocks.enabled).toHaveBeenCalledWith('RAL 2005')
    expect(s.form.materials).toEqual([
      { materialId: 11, name: '黄基墨', weight: 120 },
      { materialId: 12, name: '白基墨', weight: 80 },
    ])
    expect(mocks.confirm).not.toHaveBeenCalled()

    s.form.plannedGrams = undefined
    await s.applyStandardFormula()
    await flushPromises()
    expect(s.form.materials).toEqual([
      { materialId: 11, name: '黄基墨', weight: 60 },
      { materialId: 12, name: '白基墨', weight: 40 },
    ])
  })

  it('同色号多条启用配方时提示已带出最近更新的配方', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    await s.open()
    s.form.colorNo = 'RAL 2005'
    mocks.enabled.mockResolvedValue({
      data: {
        colorNo: 'RAL 2005', formula: formula(), enabledCount: 2, disabledCount: 0, selection: 'LATEST',
        message: '该色号有 2 条启用配方，已带出最近更新的「标准RAL2005」',
      },
    })
    await s.applyStandardFormula()
    await flushPromises()
    expect(mocks.message.info).toHaveBeenCalledWith('该色号有 2 条启用配方，已带出最近更新的「标准RAL2005」')
    expect(mocks.message.success).toHaveBeenCalled()
  })

  it.each([
    ['该色号暂无标准配方，可手工填写原料', 0, 0],
    ['该色号标准配方均已停用，请到配方库启用或手工填写原料', 0, 1],
  ])('无启用配方时给出提示且不覆盖手工原料（%s）', async (message, enabledCount, disabledCount) => {
    const w = render()
    await flushPromises()
    const s = state(w)
    await s.open()
    s.form.colorNo = 'RAL 2005'
    s.form.materials = [{ materialId: 99, name: '手工原料', weight: 5 }]
    mocks.enabled.mockResolvedValue({
      data: { colorNo: 'RAL 2005', formula: null, enabledCount, disabledCount, selection: 'NONE', message },
    })
    await s.applyStandardFormula()
    await flushPromises()
    expect(mocks.message.warning).toHaveBeenCalledWith(message)
    expect(s.form.materials).toEqual([{ materialId: 99, name: '手工原料', weight: 5 }])
    expect(mocks.confirm).not.toHaveBeenCalled()
  })

  it('覆盖已有手工原料前必须确认；取消则保持原行不变', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    await s.open()
    s.form.colorNo = 'RAL 2005'
    s.form.materials = [{ materialId: 99, name: '手工原料', weight: 5 }]
    mocks.enabled.mockResolvedValue({
      data: { colorNo: 'RAL 2005', formula: formula(), enabledCount: 1, disabledCount: 0, selection: 'SINGLE' },
    })
    mocks.confirm.mockRejectedValueOnce(new Error('cancel'))
    await s.applyStandardFormula()
    await flushPromises()
    expect(mocks.confirm).toHaveBeenCalledWith(expect.stringContaining('覆盖'), '覆盖原料行', expect.anything())
    expect(s.form.materials).toEqual([{ materialId: 99, name: '手工原料', weight: 5 }])

    mocks.confirm.mockResolvedValueOnce(undefined)
    s.form.plannedGrams = 100
    await s.applyStandardFormula()
    await flushPromises()
    expect(s.form.materials).toEqual([
      { materialId: 11, name: '黄基墨', weight: 60 },
      { materialId: 12, name: '白基墨', weight: 40 },
    ])
  })

  it('复制同色号上一罐配方并按计划量换算，且可覆盖确认', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    await s.open()
    s.form.colorNo = 'RAL 2005'
    mocks.lastBatch.mockResolvedValue({
      data: {
        batchId: 7, batchNo: 'INK-2612-0007', colorNo: 'RAL 2005', tankNo: 'T1', status: 'AVAILABLE', totalGrams: 3,
        materials: [
          { materialId: 11, name: '黄基墨', weight: 1 },
          { materialId: 12, name: '白基墨', weight: 2 },
        ],
      },
    })
    await s.copyPreviousBatch()
    await flushPromises()
    expect(mocks.lastBatch).toHaveBeenCalledWith('RAL 2005')
    expect(s.form.materials).toEqual([
      { materialId: 11, name: '黄基墨', weight: 1 },
      { materialId: 12, name: '白基墨', weight: 2 },
    ])
    expect(mocks.message.success).toHaveBeenCalledWith(expect.stringContaining('上一罐配方'))

    s.form.plannedGrams = 6
    await s.copyPreviousBatch()
    await flushPromises()
    expect(s.form.materials).toEqual([
      { materialId: 11, name: '黄基墨', weight: 2 },
      { materialId: 12, name: '白基墨', weight: 4 },
    ])
  })

  it('无上一罐时给出提示但不阻断手工新建', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    await s.open()
    s.form.colorNo = 'RAL 2005'
    s.form.materials = [{ materialId: 99, name: '手工原料', weight: 5 }]
    mocks.lastBatch.mockResolvedValue({ data: null })
    await s.copyPreviousBatch()
    await flushPromises()
    expect(mocks.message.warning).toHaveBeenCalledWith('该色号暂无上一罐配方记录，可手工填写原料')
    expect(s.form.materials).toEqual([{ materialId: 99, name: '手工原料', weight: 5 }])
    expect(mocks.confirm).not.toHaveBeenCalled()
  })
})
