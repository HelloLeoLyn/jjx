import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, shallowMount } from '@vue/test-utils'
import { nextTick } from 'vue'
import InkBatchPage from '../index.vue'
import { CommonStatusEnum } from '@/enums/common/StatusEnum'

const mocks = vi.hoisted(() => ({
  route: { query: {} as Record<string, string> },
  router: { push: vi.fn(), replace: vi.fn() },
  hasPermission: true,
  samples: vi.fn(),
  batchList: vi.fn(),
  batchDetail: vi.fn(),
  batchCreate: vi.fn(),
  batchUpdate: vi.fn(),
  batchCancel: vi.fn(),
  locations: vi.fn(),
  styles: vi.fn(),
  productInfo: vi.fn(),
  rawStock: vi.fn(),
  mixCreate: vi.fn(),
  openLines: vi.fn(),
  prompt: vi.fn(),
  confirm: vi.fn(),
  enabled: vi.fn(),
  lastBatch: vi.fn(),
  formulaCreate: vi.fn(),
  formulaUpdate: vi.fn(),
  formulaUpdateStatus: vi.fn(),
  message: { warning: vi.fn(), error: vi.fn(), success: vi.fn(), info: vi.fn() },
}))
vi.mock('vue-router', async original => ({
  ...(await original<typeof import('vue-router')>()),
  useRoute: () => mocks.route,
  useRouter: () => mocks.router,
}))
vi.mock('@/store/modules/user', () => ({
  useUserStore: () => ({
    hasPermission: () => mocks.hasPermission,
    nickName: '张三',
    userName: 'zhangsan',
  }),
}))
vi.mock('@/api/engineering/colorSample', () => ({ colorSampleApi: { list: mocks.samples } }))
vi.mock('@/api/engineering/inkBatch', () => ({
  inkBatchApi: {
    list: mocks.batchList,
    detail: mocks.batchDetail,
    create: mocks.batchCreate,
    update: mocks.batchUpdate,
    cancel: mocks.batchCancel,
    locations: mocks.locations,
    rawStock: mocks.rawStock,
  },
}))
vi.mock('@/api/engineering/inkDemand', () => ({
  inkDemandApi: { mixCreate: mocks.mixCreate, openLines: mocks.openLines },
}))
vi.mock('@/api/engineering/inkFormula', () => ({
  inkFormulaApi: {
    enabled: mocks.enabled,
    lastBatch: mocks.lastBatch,
    create: mocks.formulaCreate,
    update: mocks.formulaUpdate,
    updateStatus: mocks.formulaUpdateStatus,
  },
}))
vi.mock('@/api/inventory/material', () => ({ materialApi: { search: vi.fn() } }))
vi.mock('@/api/product/film', () => ({ filmModelApi: { styles: mocks.styles } }))
vi.mock('@/api/product', () => ({ productApi: { info: mocks.productInfo } }))
vi.mock('@/components/Selector/ProductSelector.vue', () => ({ default: { template: '<div/>' } }))
vi.mock('@/components/printing/ColorCodePicker.vue', () => ({
  default: {
    name: 'ColorCodePicker',
    props: ['modelValue'],
    emits: ['update:modelValue', 'pick'],
    template: '<div class="test-color-picker"/>',
  },
}))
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
        ElDialog: {
          props: ['modelValue', 'title'],
          emits: ['closed'],
          template:
            '<section v-if="modelValue" class="test-dialog" :data-title="title"><slot/><slot name="footer"/></section>',
        },
        ElCard: { template: '<article><slot name="header"/><slot/></article>' },
        ElFormItem: { props: ['label'], template: '<label :data-field="label"><slot/></label>' },
        ElInput: {
          props: ['modelValue', 'disabled', 'type'],
          emits: ['update:modelValue'],
          template:
            '<input :value="modelValue" :disabled="disabled" @input="$emit(\'update:modelValue\', $event.target.value)" />',
        },
        ElButton: {
          props: ['disabled', 'loading'],
          emits: ['click'],
          template: '<button :disabled="disabled" @click="$emit(\'click\')"><slot/></button>',
        },
        ElAlert: { props: ['title'], template: '<div class="test-alert">{{ title }}</div>' },
        ElTableColumn: { template: '<span/>' },
      },
    },
  })
  wrappers.push(w)
  return w
}
const state = (w: ReturnType<typeof shallowMount>) => (w.vm as any).$.setupState
const validDetail = (overrides: Record<string, unknown> = {}) => ({
  batchId: 9,
  revision: 3,
  batchNo: 'INK-2612-0009',
  tankNo: 'T1',
  locationId: 1,
  colorNo: 'RED',
  colorSample: '',
  machineType: '',
  solvent: '',
  worker: '测试员',
  mixedDate: '2026-12-01',
  remainingGrams: 2,
  status: 'AVAILABLE',
  materials: [{ materialId: 11, name: '红墨', weight: 2 }],
  ...overrides,
})
function buttonLabels(w: ReturnType<typeof shallowMount>) {
  return w.findAll('button').map(button => button.text())
}
function deferred() {
  let resolve!: (value: any) => void
  const promise = new Promise<any>(done => {
    resolve = done
  })
  return { promise, resolve }
}
async function openNewForm(w: ReturnType<typeof shallowMount>) {
  await flushPromises()
  const s = state(w)
  await s.open()
  await nextTick()
  return s
}
function fillValidMaterials(s: any) {
  s.form.colorNo = 'RED'
  s.form.materials = [
    { materialId: 11, name: '黄基墨', weight: 60 },
    { materialId: 12, name: '白基墨', weight: 40 },
  ]
}

beforeEach(() => {
  vi.clearAllMocks()
  mocks.hasPermission = true
  mocks.route.query = {}
  mocks.samples.mockReset().mockResolvedValue({ data: [] })
  mocks.batchList.mockReset().mockResolvedValue({ data: { records: [], total: 0 } })
  mocks.batchCreate.mockReset().mockResolvedValue({ data: {} })
  mocks.batchUpdate.mockReset().mockResolvedValue({ data: {} })
  mocks.batchCancel.mockReset().mockResolvedValue({ data: {} })
  mocks.locations.mockReset().mockResolvedValue({ data: [] })
  mocks.rawStock.mockReset().mockResolvedValue({ data: [] })
  mocks.productInfo.mockReset().mockResolvedValue({ data: null })
  mocks.prompt.mockReset()
  mocks.confirm.mockReset()
  mocks.enabled.mockReset().mockResolvedValue({
    data: { colorNo: 'RED', formula: null, enabledCount: 0, disabledCount: 0 },
  })
  mocks.lastBatch.mockReset()
  mocks.formulaCreate.mockReset().mockResolvedValue({ data: {} })
  mocks.formulaUpdate.mockReset()
  mocks.formulaUpdateStatus.mockReset()
  mocks.message.warning.mockReset()
  mocks.message.error.mockReset()
  mocks.message.success.mockReset()
  mocks.message.info.mockReset()
})
afterEach(() => wrappers.splice(0).forEach(w => w.unmount()))

describe('油墨调配表单保存到配方库（dev-20261216-029）', () => {
  it('新建、复制、编辑调配表单显示「保存到配方库」，详情只读弹窗不显示', async () => {
    const newPage = render()
    const newState = await openNewForm(newPage)
    await nextTick()
    expect(buttonLabels(newPage)).toContain('保存到配方库')

    mocks.batchDetail.mockResolvedValue({ data: validDetail() })
    const copyPage = render()
    await flushPromises()
    await state(copyPage).open({ batchId: 9 } as any, false, true)
    await flushPromises()
    await nextTick()
    expect(buttonLabels(copyPage)).toContain('保存到配方库')

    mocks.batchDetail.mockResolvedValue({ data: validDetail() })
    const editPage = render()
    await flushPromises()
    await state(editPage).open({ batchId: 9 } as any, false)
    await flushPromises()
    await nextTick()
    expect(buttonLabels(editPage)).toContain('保存到配方库')

    expect(typeof newState.openFormulaLibrarySave).toBe('function')
  })

  it('详情只读弹窗不显示「保存到配方库」写入口', async () => {
    mocks.batchDetail.mockResolvedValue({ data: validDetail() })
    const w = render()
    await flushPromises()
    await state(w).open({ batchId: 9, status: 'AVAILABLE' } as any, true)
    await flushPromises()
    await nextTick()
    expect(buttonLabels(w)).not.toContain('保存到配方库')
  })

  it('无 ink:edit 权限不显示「保存到配方库」，直接调用也不会打开弹窗', async () => {
    mocks.hasPermission = false
    const w = render()
    const s = await openNewForm(w)
    await nextTick()
    expect(buttonLabels(w)).not.toContain('保存到配方库')
    fillValidMaterials(s)
    s.openFormulaLibrarySave()
    expect(s.formulaLibVisible).toBe(false)
    expect(mocks.enabled).not.toHaveBeenCalled()
    expect(mocks.formulaCreate).not.toHaveBeenCalled()
  })

  it('缺少色号、原料行未选物料、克数不合法或原料重复时提示并不调接口', async () => {
    const w = render()
    const s = await openNewForm(w)

    s.openFormulaLibrarySave()
    expect(mocks.message.warning).toHaveBeenLastCalledWith(expect.stringContaining('请先填写色号'))

    s.form.colorNo = 'RED'
    s.form.materials = [{ materialId: 11, name: '红墨', weight: 1 }, { name: '白墨', weight: 2 }]
    s.openFormulaLibrarySave()
    expect(mocks.message.warning).toHaveBeenLastCalledWith(expect.stringContaining('第 2 行原料未选择物料'))

    s.form.materials = [{ materialId: 11, name: '红墨', weight: 0 }]
    s.openFormulaLibrarySave()
    expect(mocks.message.warning).toHaveBeenLastCalledWith(expect.stringContaining('第 1 行原料克数须大于 0'))

    s.form.materials = [
      { materialId: 11, name: '红墨', weight: 1 },
      { materialId: 11, name: '红墨（重复）', weight: 2 },
    ]
    s.openFormulaLibrarySave()
    expect(mocks.message.warning).toHaveBeenLastCalledWith(expect.stringContaining('同一配方原料不能重复'))

    s.form.materials = []
    s.openFormulaLibrarySave()
    expect(mocks.message.warning).toHaveBeenLastCalledWith(expect.stringContaining('请至少添加一条原料'))

    expect(s.formulaLibVisible).toBe(false)
    expect(mocks.enabled).not.toHaveBeenCalled()
    expect(mocks.formulaCreate).not.toHaveBeenCalled()
    expect(mocks.batchCreate).not.toHaveBeenCalled()
    expect(mocks.batchUpdate).not.toHaveBeenCalled()
  })

  it('点击后打开小弹窗并预填色号、默认名称、启用状态与原料行，已有启用配方时提示', async () => {
    mocks.enabled.mockResolvedValue({
      data: { colorNo: 'RED', formula: null, enabledCount: 2, disabledCount: 1, selection: 'LATEST' },
    })
    const w = render()
    const s = await openNewForm(w)
    fillValidMaterials(s)
    await nextTick()

    const libraryButton = w.findAll('button').find(button => button.text() === '保存到配方库')!
    await libraryButton.trigger('click')
    await flushPromises()

    expect(s.formulaLibVisible).toBe(true)
    expect(mocks.enabled).toHaveBeenCalledWith('RED')
    expect(s.formulaLibForm).toEqual({
      colorNo: 'RED',
      name: 'RED 标准配方',
      status: CommonStatusEnum.NORMAL.value,
      remark: '',
    })
    expect(s.formulaLibLines).toEqual([
      { materialId: 11, name: '黄基墨', grams: 60 },
      { materialId: 12, name: '白基墨', grams: 40 },
    ])
    expect(w.text()).toContain('该色号已有 2 条启用配方；带出时取最近更新的一条')
    expect(mocks.formulaUpdateStatus).not.toHaveBeenCalled()
    expect(mocks.formulaCreate).not.toHaveBeenCalled()
  })

  it('该色号没有启用配方时不显示已有配方提示', async () => {
    const w = render()
    const s = await openNewForm(w)
    fillValidMaterials(s)
    await nextTick()
    s.openFormulaLibrarySave()
    await flushPromises()
    expect(s.formulaLibEnabledCount).toBe(0)
    expect(w.text()).not.toContain('该色号已有')
  })

  it('保存调用 inkFormulaApi.create，payload 正确，成功提示且不扣料、不改调配单与当前表单', async () => {
    const w = render()
    const s = await openNewForm(w)
    fillValidMaterials(s)
    s.form.tankNo = 'QA010'
    s.form.locationId = 10
    s.form.worker = '测试员'
    s.form.mixedDate = '2026-12-03'
    await nextTick()
    const before = JSON.parse(JSON.stringify(s.form))
    s.openFormulaLibrarySave()
    await flushPromises()

    s.formulaLibForm.name = '  客户标准配方  '
    s.formulaLibForm.status = CommonStatusEnum.DISABLED.value
    s.formulaLibForm.remark = '  备注内容  '
    await s.submitFormulaLibrarySave()
    await flushPromises()

    expect(mocks.formulaCreate).toHaveBeenCalledTimes(1)
    expect(mocks.formulaCreate).toHaveBeenCalledWith({
      colorNo: 'RED',
      name: '客户标准配方',
      status: CommonStatusEnum.DISABLED.value,
      remark: '备注内容',
      lines: [
        { materialId: 11, grams: 60 },
        { materialId: 12, grams: 40 },
      ],
    })
    expect(mocks.message.success).toHaveBeenCalledWith(expect.stringContaining('已保存到配方库'))
    expect(s.formulaLibVisible).toBe(false)
    expect(mocks.batchCreate).not.toHaveBeenCalled()
    expect(mocks.batchUpdate).not.toHaveBeenCalled()
    expect(mocks.batchCancel).not.toHaveBeenCalled()
    expect(mocks.mixCreate).not.toHaveBeenCalled()
    expect(s.form).toEqual(before)
  })

  it('配方名称必填，空白名称不提交', async () => {
    const w = render()
    const s = await openNewForm(w)
    fillValidMaterials(s)
    await nextTick()
    s.openFormulaLibrarySave()
    await flushPromises()
    s.formulaLibForm.name = '   '
    await s.submitFormulaLibrarySave()
    expect(mocks.message.warning).toHaveBeenLastCalledWith('请填写配方名称')
    expect(mocks.formulaCreate).not.toHaveBeenCalled()
    expect(s.formulaLibVisible).toBe(true)
  })

  it('保存进行中重复点击只调用一次接口', async () => {
    const pending = deferred()
    mocks.formulaCreate.mockReturnValueOnce(pending.promise)
    const w = render()
    const s = await openNewForm(w)
    fillValidMaterials(s)
    await nextTick()
    s.openFormulaLibrarySave()
    await flushPromises()

    const first = s.submitFormulaLibrarySave()
    const second = s.submitFormulaLibrarySave()
    expect(s.formulaLibSaving).toBe(true)
    expect(mocks.formulaCreate).toHaveBeenCalledTimes(1)
    pending.resolve({ data: {} })
    await Promise.all([first, second])
    await flushPromises()
    expect(mocks.formulaCreate).toHaveBeenCalledTimes(1)
    expect(mocks.message.success).toHaveBeenCalledTimes(1)
    expect(s.formulaLibVisible).toBe(false)
  })

  it('保存失败在弹窗内显示后端错误信息并保持打开，可修改后重试', async () => {
    mocks.formulaCreate.mockRejectedValueOnce(new Error('同一配方原料不能重复'))
    const w = render()
    const s = await openNewForm(w)
    fillValidMaterials(s)
    await nextTick()
    s.openFormulaLibrarySave()
    await flushPromises()

    await s.submitFormulaLibrarySave()
    await flushPromises()
    expect(mocks.formulaCreate).toHaveBeenCalledTimes(1)
    expect(s.formulaLibError).toBe('同一配方原料不能重复')
    expect(w.text()).toContain('同一配方原料不能重复')
    expect(s.formulaLibVisible).toBe(true)
    expect(s.formulaLibSaving).toBe(false)
    expect(mocks.message.success).not.toHaveBeenCalled()

    mocks.formulaCreate.mockResolvedValueOnce({ data: {} })
    await s.submitFormulaLibrarySave()
    await flushPromises()
    expect(mocks.formulaCreate).toHaveBeenCalledTimes(2)
    expect(s.formulaLibVisible).toBe(false)
    expect(mocks.message.success).toHaveBeenCalledWith(expect.stringContaining('已保存到配方库'))
  })
})
