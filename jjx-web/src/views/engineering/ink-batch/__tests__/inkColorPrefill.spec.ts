import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, shallowMount } from '@vue/test-utils'
import { nextTick } from 'vue'
import InkBatchPage from '../index.vue'
import { InkBatchStatusEnum, InkSourceTypeEnum } from '@/enums/product/inkBatch'

const mocks = vi.hoisted(() => ({
  route: { query: {} as Record<string, string> },
  router: { push: vi.fn(), replace: vi.fn() },
  samples: vi.fn(), list: vi.fn(), detail: vi.fn(), create: vi.fn(), update: vi.fn(), cancel: vi.fn(), locations: vi.fn(), styles: vi.fn(), productInfo: vi.fn(),
  rawStock: vi.fn(),
  mixCreate: vi.fn(),
  openLines: vi.fn(),
  prompt: vi.fn(),
  message: { warning: vi.fn(), error: vi.fn(), success: vi.fn(), info: vi.fn() },
}))
vi.mock('vue-router', async original => ({ ...(await original<typeof import('vue-router')>()), useRoute: () => mocks.route, useRouter: () => mocks.router }))
vi.mock('@/store/modules/user', () => ({ useUserStore: () => ({ hasPermission: () => true, nickName: '张三', userName: 'zhangsan' }) }))
vi.mock('@/api/engineering/colorSample', () => ({ colorSampleApi: { list: mocks.samples } }))
vi.mock('@/api/engineering/inkBatch', () => ({ inkBatchApi: { list: mocks.list, detail: mocks.detail, create: mocks.create, update: mocks.update, cancel: mocks.cancel, locations: mocks.locations, rawStock: mocks.rawStock } }))
vi.mock('@/api/engineering/inkDemand', () => ({ inkDemandApi: { mixCreate: mocks.mixCreate, openLines: mocks.openLines } }))
vi.mock('@/api/inventory/material', () => ({ materialApi: { search: vi.fn() } }))
vi.mock('@/api/product/film', () => ({ filmModelApi: { styles: mocks.styles } }))
vi.mock('@/api/product', () => ({ productApi: { info: mocks.productInfo } }))
vi.mock('@/components/Selector/ProductSelector.vue', () => ({ default: { template: '<div/>' } }))
vi.mock('@/components/printing/ColorCodePicker.vue', () => ({ default: { name: 'ColorCodePicker', props: ['modelValue'], emits: ['update:modelValue', 'pick'], template: '<div class="test-color-picker"/>' } }))
vi.mock('element-plus', async original => ({
  ...(await original<typeof import('element-plus')>()),
  ElMessage: mocks.message,
  ElMessageBox: { prompt: mocks.prompt },
}))
const wrappers: ReturnType<typeof shallowMount>[] = []
function render(materialRow?: Record<string, any>, actionRow?: Record<string, any>) {
  const w = shallowMount(InkBatchPage, { global: {
    renderStubDefaultSlot: true, directives: { loading: () => {} },
    stubs: {
      ElDialog: { props: ['modelValue'], emits: ['closed'], template: '<section v-if="modelValue" data-dialog><slot/><slot name="footer"/></section>' },
      ElCard: { template: '<article><slot name="header"/><slot/></article>' },
      ElFormItem: { props: ['label'], template: '<label :data-field="label"><slot/></label>' },
      ElInput: { props: ['modelValue', 'disabled'], emits: ['update:modelValue'], template: '<input :value="modelValue" :disabled="disabled" @input="$emit(\'update:modelValue\', $event.target.value)" />' },
      ElButton: { emits: ['click'], template: '<button @click="$emit(\'click\')"><slot/></button>' },
      ElDropdown: { template: '<div class="test-dropdown"><slot/><slot name="dropdown"/></div>' },
      ElDropdownItem: { emits: ['click'], template: '<button @click="$emit(\'click\')"><slot/></button>' },
      ElTableColumn: (materialRow || actionRow)
        ? {
            props: ['label'],
            inheritAttrs: false,
            setup(props, { slots }) {
              return () => {
                const label = String(props.label || '')
                if (materialRow && label.startsWith('原料（')) return slots.default?.({ row: materialRow, $index: 0 })
                if (actionRow && ['操作', '调配单号', '色号', '当前位置', '关联产品 / 机种', '调配信息', '剩余量', '状态'].includes(label)) return slots.default?.({ row: actionRow, $index: 0 })
                return null
              }
            },
          }
        : { template: '<span/>' },
    },
  } })
  wrappers.push(w); return w
}
const state = (w: ReturnType<typeof shallowMount>) => (w.vm as any).$.setupState
function deferred() {
  let resolve!: (value: any) => void
  const promise = new Promise<any>(done => { resolve = done })
  return { promise, resolve }
}
function pick(w: ReturnType<typeof shallowMount>, code: string, hex?: string | null) {
  const picker = w.findComponent({ name: 'ColorCodePicker' })
  picker.vm.$emit('update:modelValue', code)
  picker.vm.$emit('pick', { code, hex })
}
const validDetail = (overrides: Record<string, unknown> = {}) => ({
  batchId: 9, revision: 3, batchNo: 'INK-2612-0009', tankNo: 'T1', locationId: 1, colorNo: 'C1', colorSample: '', machineType: '',
  solvent: '', worker: '测试员', mixedDate: '2026-12-01', remainingGrams: 2, status: 'AVAILABLE',
  materials: [{ name: '原料一', weight: 2 }],
  ...overrides,
})
beforeEach(() => {
  vi.clearAllMocks(); mocks.route.query = {}
  mocks.samples.mockReset().mockResolvedValue({ data: [{ code: 'RED', hex: '#C8102E' }] })
  mocks.list.mockReset().mockResolvedValue({ data: { records: [], total: 0 } })
  mocks.create.mockReset().mockResolvedValue({ data: {} })
  mocks.cancel.mockReset().mockResolvedValue({ data: {} })
  mocks.mixCreate.mockReset().mockResolvedValue({ data: { batchId: 9, replayed: false } })
  mocks.openLines.mockReset().mockResolvedValue({ data: [] })
  mocks.prompt.mockReset().mockResolvedValue({ value: '颜色调配错了' })
  mocks.detail.mockReset()
  mocks.locations.mockReset().mockResolvedValue({ data: ['A-1 油墨柜', 'B-2 层板'] })
  mocks.rawStock.mockReset().mockResolvedValue({ data: [] })
  mocks.productInfo.mockReset().mockResolvedValue({ data: { productId: 3, productCode: 'P003', productName: '产品三', machineModel: 'M-003' } })
})
afterEach(() => wrappers.splice(0).forEach(w => w.unmount()))

describe('油墨调配页面色号带出', () => {
  it.each([false, true])('详情带派生字段时编辑/复制=%s保留配方显示，并提交正确版本和来源', async copying => {
    const detail = {
      batchId: 9, revision: 4, batchNo: 'INK-2612-0009', tankNo: 'T1', locationId: 1, colorNo: 'RED',
      colorSample: '#C8102E', colorSampleNote: '签样说明', machineType: 'A', productId: 3,
      productName: '显示名', totalGrams: 4, location: '旧位置', solvent: '溶剂说明',
      worker: '原调墨员', mixedDate: '2026-12-01', remainingGrams: 3, status: 'AVAILABLE',
      purpose: 'TRIAL', plannedGrams: 4,
      sourceType: InkSourceTypeEnum.WORK_SPEC.value, sourceId: 15, sourceNo: 'SPEC-15', sourceProcess: '丝印',
      materials: [{ materialId: 11, name: '红墨', weight: 1, percentage: 25 }, { materialId: 12, name: '白墨', weight: 3, percentage: 75 }],
    }
    mocks.detail.mockResolvedValue({ data: detail })
    mocks.update.mockResolvedValue({ data: {} })
    const w = render(); const s = state(w)
    await s.open({ batchId: 9 } as any, false, copying); await flushPromises()
    expect(s.form.materials[0].percentage).toBe(25)
    expect(s.form.materials.map((row: any) => row.weight)).toEqual([1, 3])
    if (copying) {
      expect(s.form.expectedRevision).toBeUndefined()
      expect(s.currentBatchNo).toBe('')
      s.form.tankNo = 'T2'
      s.form.locationId = 2
    } else {
      expect(s.form.expectedRevision).toBe(4)
      s.form.reason = '修正剩余量'
    }
    await s.save()
    const sent = copying ? mocks.create.mock.calls[0][0] : mocks.update.mock.calls[0][1]
    expect(sent).toMatchObject({
      colorSample: '#C8102E', colorSampleNote: '签样说明', sourceId: 15, sourceNo: 'SPEC-15',
      purpose: 'TRIAL', plannedGrams: 4,
      materials: [{ materialId: 11, name: '红墨', weight: 1 }, { materialId: 12, name: '白墨', weight: 3 }],
    })
    if (copying) {
      expect(mocks.update).not.toHaveBeenCalled()
      expect(sent).toMatchObject({ tankNo: 'T2', locationId: 2, worker: '张三', remainingGrams: 0 })
      expect(sent.expectedRevision).toBeUndefined()
    } else {
      expect(mocks.create).not.toHaveBeenCalled()
      expect(mocks.update).toHaveBeenCalledWith(9, expect.objectContaining({ expectedRevision: 4, reason: '修正剩余量' }))
    }
    expect(mocks.message.error).not.toHaveBeenCalled()
    expect(mocks.message.success).toHaveBeenCalledWith('调配记录已保存')
  })

  it('新建调配不再提供独立色号查色入口', async () => {
    const w = render(); await flushPromises()
    const labels = w.findAll('button').map(button => button.text())
    expect(labels).not.toContain('色号查色')
    expect(state(w).colorReferenceVisible).toBeUndefined()
    expect(w.text()).not.toContain('色号查色')
  })

  it('新建时调墨员默认当前操作员、调墨日期默认当天', async () => {
    const w = render(); const s = state(w); await s.open()
    expect(s.form.worker).toBe('张三')
    expect(s.form.mixedDate).toMatch(/^\d{4}-\d{2}-\d{2}$/)
  })
  it.each([InkSourceTypeEnum.PRODUCTION_ORDER.value, InkSourceTypeEnum.WORK_SPEC.value])('从%s预填打开即带出色样，保留来源资料', async sourceType => {
    mocks.route.query = { create: '1', colorNo: 'RED', productId: '3', sourceId: '9', sourceNo: 'QA-SOURCE', sourceType }
    const w = render(); await flushPromises(); const s = state(w)
    expect(w.find('[data-dialog]').exists()).toBe(true)
    expect(mocks.samples).toHaveBeenCalledWith({ keyword: 'RED', limit: 20 })
    expect(s.form).toMatchObject({ colorNo: 'RED', colorSample: '#C8102E', productId: 3, machineType: 'M-003', sourceType, sourceId: 9, sourceNo: 'QA-SOURCE' })
    expect(s.productOptions[0].productName).toBe('产品三')
    expect(w.find('[data-field="色样"]').text()).toContain('#C8102E')
  })
  it('从样式选色号时带入关联产品与机种', async () => {
    const w = render(); const s = state(w); await s.open()
    s.pickStyle({ colorNo: 'RED', productId: 3 }); await flushPromises()
    expect(s.form).toMatchObject({ colorNo: 'RED', productId: 3, machineType: 'M-003' })
    expect(s.productOptions[0].productName).toBe('产品三')
  })
  it('换产品后旧产品请求不能覆盖', async () => {
    const pending = deferred(); mocks.productInfo.mockReturnValueOnce(pending.promise)
    const w = render(); const s = state(w); await s.open()
    s.pickStyle({ colorNo: 'RED', productId: 3 })
    expect(mocks.productInfo).toHaveBeenCalledWith(3)
    s.onProductChange(4, { productId: 4, productName: '产品四', machineModel: 'M-004' })
    s.form.productId = 4
    pending.resolve({ data: { productId: 3, productName: '产品三', machineModel: 'M-003' } })
    await flushPromises()
    expect(s.form).toMatchObject({ colorNo: 'RED', productId: 4, machineType: 'M-004' })
  })
  it('从无关联产品的样式选色号时保留已选产品', async () => {
    const w = render(); const s = state(w); await s.open()
    s.form.productId = 3; s.form.machineType = '手动机种'
    s.pickStyle({ colorNo: 'BLUE', productId: null }); await flushPromises()
    expect(s.form).toMatchObject({ colorNo: 'BLUE', productId: 3, machineType: '手动机种' })
    expect(mocks.productInfo).not.toHaveBeenCalled()
  })
  it.each(['', '已有说明'])('选色号替换文字时追加说明，保留原说明=%s并随保存提交', async originalNote => {
    const w = render(); const s = state(w); await s.open(); await flushPromises()
    // 色样不再手输：历史文字色值只在带出色卡色值时迁移进说明。
    s.form.colorSample = '客户样卡偏红'
    s.form.colorSampleNote = originalNote
    pick(w, 'RED', '#c8102e'); await flushPromises()
    const note = originalNote ? `${originalNote}\n客户样卡偏红` : '客户样卡偏红'
    expect(s.form.colorSample).toBe('#c8102e'); expect(s.form.colorSampleNote).toBe(note)
    Object.assign(s.form, { tankNo: 'QA010', locationId: 10, worker: '测试员', mixedDate: '2026-12-03', materials: [{ materialId: 1, name: '原料一', weight: 1 }] })
    await s.save()
    expect(mocks.create).toHaveBeenCalledWith(expect.objectContaining({ colorSample: '#c8102e', colorSampleNote: note }))
  })
  it.each(['#C8102E', '#c8102e'])('已有合法色值%s在选样式和选色号时均不覆盖', async hex => {
    const w = render(); const s = state(w); await s.open(); await flushPromises()
    Object.assign(s.form, { colorSample: hex, colorSampleNote: '已有说明' })
    s.pickStyle({ colorNo: 'BLUE' }); pick(w, 'RED', '#000000'); await flushPromises()
    expect(s.form.colorSample).toBe(hex); expect(s.form.colorSampleNote).toBe('已有说明')
    expect(mocks.samples).not.toHaveBeenCalled()
  })
  it('选样式同样查询色卡并迁移文字，保留等待期间新增的说明', async () => {
    const pending = deferred(); mocks.samples.mockReturnValueOnce(pending.promise)
    const w = render(); const s = state(w); await s.open()
    Object.assign(s.form, { colorSample: '客户实物', colorSampleNote: '旧说明' })
    s.pickStyle({ colorNo: 'RED' }); s.form.colorSampleNote += '；新补充'
    pending.resolve({ data: [{ code: 'RED', hex: '#C8102E' }] }); await flushPromises()
    expect(s.form.colorSample).toBe('#C8102E'); expect(s.form.colorSampleNote).toBe('旧说明；新补充\n客户实物')
  })
  it.each(['', '客户手输值'])('没有匹配色卡保留原色样=%s，不改说明', async original => {
    mocks.samples.mockResolvedValue({ data: [{ code: 'OTHER', hex: '#123456' }] })
    const w = render(); const s = state(w); await s.open(); s.form.colorSample = original; s.form.colorSampleNote = '保留'
    s.pickStyle({ colorNo: 'UNKNOWN' }); await flushPromises()
    expect(s.form.colorSample).toBe(original); expect(s.form.colorSampleNote).toBe('保留'); expect(mocks.message.error).not.toHaveBeenCalled()
  })
  it.each(['#ABC', '#12345678', 'red'])('色卡返回非法颜色%s也不能写入色样', async hex => {
    mocks.samples.mockResolvedValue({ data: [{ code: 'RED', hex }] })
    const w = render(); const s = state(w); await s.open(); s.form.colorSample = '文字'
    pick(w, 'RED', hex); await flushPromises()
    expect(s.form.colorSample).toBe('文字'); expect(s.form.colorSampleNote).toBe('')
  })
  it('色卡接口失败静默保留历史色样，仍可保存', async () => {
    mocks.samples.mockRejectedValue(new Error('offline'))
    const w = render(); const s = state(w); await s.open()
    Object.assign(s.form, { colorSample: '手输文字', colorSampleNote: '原说明', tankNo: 'QA010', locationId: 10, worker: '测试员', mixedDate: '2026-12-03', materials: [{ materialId: 1, name: '原料一', weight: 1 }] })
    s.pickStyle({ colorNo: 'RED' }); await flushPromises(); await s.save()
    expect(mocks.message.error).not.toHaveBeenCalled()
    expect(mocks.create).toHaveBeenCalledWith(expect.objectContaining({ colorSample: '手输文字', colorSampleNote: '原说明' }))
  })
  it('预填旧请求不能覆盖后来选样式的结果', async () => {
    const old = deferred(), latest = deferred(); mocks.samples.mockReturnValueOnce(old.promise).mockReturnValueOnce(latest.promise)
    mocks.route.query = { create: '1', colorNo: 'RED' }
    const w = render(); const s = state(w); s.pickStyle({ colorNo: 'BLUE' })
    latest.resolve({ data: [{ code: 'BLUE', hex: '#0000FF' }] }); await flushPromises()
    old.resolve({ data: [{ code: 'RED', hex: '#FF0000' }] }); await flushPromises()
    expect(s.form.colorNo).toBe('BLUE'); expect(s.form.colorSample).toBe('#0000FF')
  })
  it('同色号后发请求优先，旧响应先到也不能回填', async () => {
    const old = deferred(), latest = deferred(); mocks.samples.mockReturnValueOnce(old.promise).mockReturnValueOnce(latest.promise)
    const w = render(); const s = state(w); await s.open()
    s.pickStyle({ colorNo: 'RED' }); pick(w, 'RED', null)
    old.resolve({ data: [{ code: 'RED', hex: '#FF0000' }] }); await flushPromises(); expect(s.form.colorSample).toBe('')
    latest.resolve({ data: [{ code: 'RED', hex: '#C8102E' }] }); await flushPromises(); expect(s.form.colorSample).toBe('#C8102E')
  })
  it('选色号异步响应不能覆盖随后触发的新预填', async () => {
    const old = deferred(); mocks.samples.mockReturnValueOnce(old.promise).mockResolvedValueOnce({ data: [{ code: 'BLUE', hex: '#0000FF' }] })
    const w = render(); const s = state(w); await s.open(); pick(w, 'RED', null)
    mocks.route.query = { create: '1', colorNo: 'BLUE' }; s.applyQueryPrefill(); await flushPromises()
    old.resolve({ data: [{ code: 'RED', hex: '#FF0000' }] }); await flushPromises()
    expect(s.form.colorNo).toBe('BLUE'); expect(s.form.colorSample).toBe('#0000FF')
  })
  it('等待期间清空色号时不接受旧取色响应', async () => {
    const old = deferred(); mocks.samples.mockReturnValueOnce(old.promise)
    const w = render(); const s = state(w); await s.open(); pick(w, 'RED', null)
    w.findComponent({ name: 'ColorCodePicker' }).vm.$emit('update:modelValue', '')
    old.resolve({ data: [{ code: 'RED', hex: '#FF0000' }] }); await flushPromises()
    expect(s.form.colorNo).toBe(''); expect(s.form.colorSample).toBe('')
  })
  it('选色号已有颜色时使先前样式请求失效', async () => {
    const old = deferred(); mocks.samples.mockReturnValueOnce(old.promise)
    const w = render(); const s = state(w); await s.open(); s.pickStyle({ colorNo: 'RED' })
    pick(w, 'BLUE', '#0000FF'); old.resolve({ data: [{ code: 'RED', hex: '#FF0000' }] }); await flushPromises()
    expect(s.form.colorSample).toBe('#0000FF')
  })
  it.each(['#ABCDEF', '后来输入的文字'])('等待期间用户改色样为%s时不回填也不迁移旧文字', async manual => {
    const old = deferred(); mocks.samples.mockReturnValueOnce(old.promise)
    const w = render(); const s = state(w); await s.open(); s.form.colorSample = '原文字'; s.pickStyle({ colorNo: 'RED' }); s.form.colorSample = manual
    old.resolve({ data: [{ code: 'RED', hex: '#FF0000' }] }); await flushPromises()
    expect(s.form.colorSample).toBe(manual); expect(s.form.colorSampleNote).toBe('')
  })
  it.each(['close', 'reopen', 'unmount'])('%s后不接受旧表单请求，即使色号相同', async action => {
    const old = deferred(); mocks.samples.mockReturnValueOnce(old.promise)
    mocks.route.query = { create: '1', colorNo: 'RED' }
    const w = render(); const s = state(w); const original = s.form
    if (action === 'close') s.visible = false
    else if (action === 'reopen') { await s.open(); s.form.colorNo = 'RED' }
    else w.unmount()
    old.resolve({ data: [{ code: 'RED', hex: '#FF0000' }] }); await flushPromises()
    expect(original.colorSample).toBe(''); expect(s.form.colorSample).toBe('')
  })

  it('从需求合并调墨进入时带出色号与建议克数，保存走合并入口', async () => {
    mocks.route.query = {
      create: '1',
      colorNo: 'RED',
      suggestedGrams: '12.5',
      mixRequestId: 'mix-12345678',
      demandLineIds: '3,4',
    }
    const w = render()
    await flushPromises()
    const s = state(w)
    expect(s.mixContext).toEqual({ requestId: 'mix-12345678', lineIds: [3, 4] })
    expect(s.mixSuggestedGrams).toBe(12.5)
    expect(s.mixDemandCount).toBe(2)
    expect(s.form.plannedGrams).toBe(12.5)
    expect(w.find('.mix-tip').exists()).toBe(true)
    Object.assign(s.form, {
      tankNo: 'QA010', locationId: 10,
      colorNo: 'RED',
      worker: '测试员',
      mixedDate: '2026-12-03',
      materials: [{ materialId: 1, name: '原料一', weight: 12.5 }],
    })
    await s.save()
    expect(mocks.mixCreate).toHaveBeenCalledWith(
      expect.objectContaining({ colorNo: 'RED', tankNo: 'QA010', locationId: 10 }),
      { requestId: 'mix-12345678', lineIds: [3, 4] }
    )
    const sent = mocks.mixCreate.mock.calls[0][0]
    expect(sent).not.toHaveProperty('purpose')
    expect(mocks.create).not.toHaveBeenCalled()
    expect(s.mixContext).toBeUndefined()
    expect(mocks.message.success).toHaveBeenCalledWith('调配已入库，2 条需求行已生成分配计划')
  })

  it('新建弹窗内选需求回填色号与参与行，保存仍走 mixCreate 同一张调配单', async () => {
    const w = render(); const s = state(w); await s.open(); await flushPromises()
    s.onDemandPicked({ colorNo: 'RED', lineIds: [3, 4], suggestedGrams: 14, lines: [] } as any)
    await flushPromises()
    expect(s.form.colorNo).toBe('RED')
    expect(s.mixContext).toEqual({ requestId: expect.any(String), lineIds: [3, 4] })
    expect(s.mixDemandCount).toBe(2)
    expect(s.mixSuggestedGrams).toBe(14)
    expect(s.form.plannedGrams).toBe(14)
    expect(w.text()).toContain('参与 2 行，建议 14.000 g')
    Object.assign(s.form, { tankNo: 'QA010', locationId: 10, worker: '测试员', mixedDate: '2026-12-03', materials: [{ materialId: 1, name: '原料一', weight: 14 }] })
    await s.save()
    expect(mocks.mixCreate).toHaveBeenCalledWith(
      expect.objectContaining({ colorNo: 'RED', tankNo: 'QA010', locationId: 10 }),
      { requestId: expect.any(String), lineIds: [3, 4] }
    )
    expect(mocks.create).not.toHaveBeenCalled()
    expect(mocks.mixCreate).toHaveBeenCalledTimes(1)
  })

  it('选需求后手工改色号会清除所选需求，保存回普通新建', async () => {
    const w = render(); const s = state(w); await s.open(); await flushPromises()
    s.onDemandPicked({ colorNo: 'RED', lineIds: [3], suggestedGrams: 5, lines: [] } as any)
    await nextTick()
    s.form.colorNo = 'BLUE'
    await nextTick()
    expect(s.mixContext).toBeUndefined()
    expect(s.form.plannedGrams).toBeUndefined()
    expect(mocks.message.warning).toHaveBeenCalledWith('色号已变更，已清除所选需求；保存将按普通新建处理')
    Object.assign(s.form, { tankNo: 'QA010', locationId: 10, worker: '测试员', mixedDate: '2026-12-03', materials: [{ materialId: 1, name: '原料一', weight: 1 }] })
    await s.save()
    expect(mocks.create).toHaveBeenCalled()
    expect(mocks.mixCreate).not.toHaveBeenCalled()
  })

  it('选需求入口按当前色号过滤并打开共用选择器', async () => {
    const w = render(); const s = state(w); await s.open(); await flushPromises()
    s.form.colorNo = 'RED'
    await nextTick()
    const picker = w.findComponent({ name: 'DemandLinePicker' })
    expect(picker.exists()).toBe(true)
    expect(picker.props('colorNo')).toBe('RED')
    expect(w.text()).toContain('未选需求时按普通新建保存')
  })
  it('普通新建不带需求计划，仍走调配单创建', async () => {
    const w = render()
    const s = state(w)
    await s.open()
    Object.assign(s.form, {
      tankNo: 'QA010', locationId: 10,
      colorNo: 'C1',
      worker: '测试员',
      mixedDate: '2026-12-03',
      materials: [{ materialId: 1, name: '原料一', weight: 1 }],
    })
    await s.save()
    expect(mocks.create).toHaveBeenCalled()
    expect(mocks.mixCreate).not.toHaveBeenCalled()
  })
  it('油墨位置使用受控选择器，停止读取最近自由文本；保存提交所选 location_id 与小格号', async () => {
    const w = render(); const s = state(w); await s.open(); await flushPromises()
    const selector = w.findComponent({ name: 'InkLocationPicker' })
    expect(selector.exists()).toBe(true)
    expect(selector.props('locationDisabled')).toBe(false)
    expect(mocks.locations).not.toHaveBeenCalled()
    expect(w.findComponent({ name: 'StorageLocationSelect' }).exists()).toBe(false)
    selector.vm.$emit('update:modelValue', '1')
    selector.vm.$emit('update:slotNo', 3)
    await nextTick()
    expect(s.form.locationId).toBe('1')
    expect(s.form.slotNo).toBe(3)
    Object.assign(s.form, { colorNo: 'C1', worker: '测试员', mixedDate: '2026-12-03', materials: [{ materialId: 1, name: '原料一', weight: 1 }] })
    await s.save()
    expect(mocks.create).toHaveBeenCalledWith(expect.objectContaining({ locationId: 1, slotNo: 3 }))
    expect(mocks.create.mock.calls[0][0]).not.toHaveProperty('location')
  })
  it('列表展示库位编码-序号，整格只显示编码；编辑回显序号且锁定库位，复制调配清空序号', async () => {
    mocks.detail.mockResolvedValue({ data: validDetail({ slotNo: 4 }) })
    const w = render(); const s = state(w); await s.open({ batchId: 9 } as any, false); await flushPromises()
    expect(s.form.slotNo).toBe(4)
    expect(w.findComponent({ name: 'InkLocationPicker' }).props('locationDisabled')).toBe(true)
    expect(w.findComponent({ name: 'InkLocationPicker' }).props('excludeBatchId')).toBe(9)
    expect(s.batchLocationLabel({ tankNo: 'T1', slotNo: 4 })).toBe('T1-4')
    expect(s.batchLocationLabel({ tankNo: 'T1', slotNo: null })).toBe('T1')
    mocks.detail.mockResolvedValue({ data: validDetail({ slotNo: 4 }) })
    await s.open({ batchId: 9 } as any, false, true); await flushPromises()
    expect(s.form.slotNo).toBeUndefined()
  })
  it('详情显示只读调配单号', async () => {
    mocks.detail.mockResolvedValue({ data: validDetail({ revision: 1, colorSample: '', materials: [{ materialId: 1, name: '原料一', weight: 1 }] }) })
    const w = render(); const s = state(w)
    await s.open({ batchId: 9 } as any, true); await flushPromises()
    expect(s.currentBatchNo).toBe('INK-2612-0009')
  })

  it('列表按产品筛选并同步地址参数，切换与查看全部都重新查询', async () => {
    mocks.route.query = { productId: '3', productName: '产品三' }
    const w = render(); const s = state(w); await flushPromises()
    expect(s.productFilter).toBe(3)
    expect(s.productFilterLabel).toBe('「产品三」')
    expect(s.productFilterOptions.map((item: any) => item.productId)).toEqual([3])
    expect(mocks.list).toHaveBeenCalledWith(expect.objectContaining({ productId: 3 }))
    s.onProductFilterChange(7, { productId: 7, productName: '产品7' })
    expect(s.productFilter).toBe(7)
    expect(s.router.replace).toHaveBeenCalledWith({ query: { productId: 7, productName: '产品7' } })
    expect(mocks.list.mock.calls.at(-1)?.[0]).toMatchObject({ productId: 7 })
    s.clearProductFilter()
    expect(s.productFilter).toBeUndefined()
    expect(s.router.replace).toHaveBeenLastCalledWith({ query: {} })
    expect(mocks.list.mock.calls.at(-1)?.[0].productId).toBeUndefined()
  })
})

describe('油墨调配表单精简（dev-20261213-023）', () => {
  it('普通新建不再有来源、状态与剩余量字段，只剩色号/位置/用途/计划量/原料/调墨员/日期/溶剂', async () => {
    const w = render(); const s = state(w); await s.open(); await flushPromises()
    expect(w.find('[data-field="用途"]').exists()).toBe(true)
    expect(w.find('[data-field="计划调墨量(g)"]').exists()).toBe(true)
    expect(w.find('[data-field="原料合计（入库量）"]').exists()).toBe(true)
    expect(w.find('[data-field="调墨员"]').exists()).toBe(true)
    expect(w.find('[data-field="调墨日期"]').exists()).toBe(true)
    expect(w.find('[data-field="溶剂说明"]').exists()).toBe(true)
    for (const removed of ['来源类型', '来源单号', '印刷步骤', '调配来源', '状态', '剩余(g)']) {
      expect(w.find(`[data-field="${removed}"]`).exists()).toBe(false)
    }
  })
  it('普通新建默认用途备货、计划量留空、原料为空行且不预置 1g', async () => {
    const w = render(); const s = state(w); await s.open()
    expect(s.form.purpose).toBe('STOCK')
    expect(s.form.plannedGrams).toBeUndefined()
    expect(s.form.materials).toEqual([{ name: '', weight: undefined }])
  })
  it('原料空行保存被拒并提示', async () => {
    const w = render(); const s = state(w); await s.open(); await flushPromises()
    Object.assign(s.form, { tankNo: 'QA010', locationId: 10, colorNo: 'C1', worker: '测试员', mixedDate: '2026-12-03' })
    await s.save()
    expect(mocks.create).not.toHaveBeenCalled()
    expect(mocks.message.warning).toHaveBeenCalledWith('原料明细不能为空：请填写每条原料的名称和重量（g）')
  })
  it('原料合计只读展示入库量，并按计划量实时提示差额/多余', async () => {
    const w = render(); const s = state(w); await s.open(); await flushPromises()
    const field = () => w.find('[data-field="原料合计（入库量）"]')
    expect(field().find('input').attributes('disabled')).toBeDefined()
    s.form.materials = [{ name: '原料一', weight: 2 }, { name: '原料二', weight: 3 }]
    s.form.plannedGrams = 4
    await nextTick()
    expect(s.materialTotal).toBe(5)
    expect(field().find('input').element).toHaveProperty('value', '5.000 g')
    expect(s.totalHint.text).toBe('多余 1.000 g 计入库存')
    s.form.plannedGrams = 6
    await nextTick()
    expect(s.totalHint.text).toBe('差额 1.000 g 留待补调')
    s.form.plannedGrams = 5
    await nextTick()
    expect(s.totalHint.text).toBe('原料合计与计划量一致')
  })
  it('表尾按原料行显示合计', async () => {
    const w = render(); const s = state(w); await s.open(); await flushPromises()
    s.form.materials = [{ name: '原料一', weight: 1.5 }, { name: '原料二', weight: 2.25 }]
    await nextTick()
    expect(s.materialSummary({ columns: [{}, {}, {}, {}] })).toEqual(['合计', '3.750 g', '', ''])
  })
  it('合并调墨隐藏用途/产品/机种，摘要展示色号、建议与入库分配', async () => {
    mocks.route.query = { create: '1', colorNo: 'RED', suggestedGrams: '12.5', mixRequestId: 'mix-1', demandLineIds: '3,4' }
    const w = render(); await flushPromises(); const s = state(w)
    expect(w.find('[data-field="用途"]').exists()).toBe(false)
    expect(w.find('[data-dialog] [data-field="产品"]').exists()).toBe(false)
    expect(w.find('[data-dialog] [data-field="机种"]').exists()).toBe(false)
    expect(w.find('.mix-tip').attributes('title')).toContain('色号 RED')
    expect(w.find('.mix-tip').attributes('title')).toContain('参与 2 行')
    s.form.materials = [{ name: '原料一', weight: 10 }]
    await nextTick()
    expect(s.saveSummary).toBe('入库 10.000 g，其中 10.000 g 分配 2 条需求，0.000 g 留库存')
    expect(s.totalHint.text).toBe('差额 2.500 g 留待补调')
    s.form.materials = [{ name: '原料一', weight: 15 }]
    await nextTick()
    expect(s.saveSummary).toBe('入库 15.000 g，其中 12.500 g 分配 2 条需求，2.500 g 留库存')
  })
  it('普通新建保存按钮旁只显示入库量，并提交用途与计划调墨量', async () => {
    const w = render(); const s = state(w); await s.open(); await flushPromises()
    Object.assign(s.form, { tankNo: 'QA010', locationId: 10, colorNo: 'C1', worker: '测试员', mixedDate: '2026-12-03', purpose: 'TRIAL', plannedGrams: 5, materials: [{ materialId: 1, name: '原料一', weight: 5 }] })
    await nextTick()
    expect(s.saveSummary).toBe('入库 5.000 g')
    await s.save()
    expect(mocks.create).toHaveBeenCalledWith(expect.objectContaining({ purpose: 'TRIAL', plannedGrams: 5, status: 'AVAILABLE' }))
  })
  it('色样为只读色块，说明折叠到「更多」', async () => {
    const w = render(); const s = state(w); await s.open(); await flushPromises()
    s.form.colorSample = '#C8102E'
    s.form.colorSampleNote = '客户样卡偏红'
    await nextTick()
    expect(w.find('[data-field="色样"] input').exists()).toBe(false)
    expect(w.find('[data-field="色样"] .color-swatch').exists()).toBe(true)
    expect(w.find('[data-field="色样"]').text()).toContain('#C8102E')
    expect(s.moreOpen).toBe(true)
    s.moreOpen = false
    await nextTick()
    const moreButton = w.findAll('button').find(button => button.text() === '更多')
    expect(moreButton).toBeTruthy()
    await moreButton!.trigger('click')
    expect(s.moreOpen).toBe(true)
  })
  it('机种由产品机种号派生且始终只读', async () => {
    const w = render(); const s = state(w); await s.open(); await flushPromises()
    const machineInput = () => w.find('[data-field="机种"] input')
    expect(machineInput().attributes('disabled')).toBeDefined()
    s.form.productId = 3
    s.onProductChange(3, { productId: 3, productName: '产品三', machineModel: 'M-003' })
    await nextTick()
    expect(s.form.machineType).toBe('M-003')
    expect(machineInput().attributes('disabled')).toBeDefined()
  })
  it('列表行报废先取详情，再按 revision 提交 status=VOID 与原因', async () => {
    mocks.detail.mockResolvedValue({ data: validDetail({ purpose: 'STOCK', plannedGrams: 2 }) })
    mocks.update.mockResolvedValue({ data: {} })
    const w = render(); const s = state(w); await flushPromises()
    mocks.prompt.mockResolvedValue({ value: '  颜色调配错了  ' })
    await s.voidBatch({ batchId: 9, status: 'AVAILABLE' })
    expect(mocks.prompt).toHaveBeenCalled()
    expect(mocks.detail).toHaveBeenCalledWith(9)
    expect(mocks.update).toHaveBeenCalledWith(9, expect.objectContaining({
      status: 'VOID', reason: '颜色调配错了', expectedRevision: 3, colorNo: 'C1',
      purpose: 'STOCK', plannedGrams: 2,
      materials: [{ name: '原料一', weight: 2 }],
    }))
    expect(mocks.create).not.toHaveBeenCalled()
    expect(mocks.message.success).toHaveBeenCalledWith('调配记录已报废，剩余量已清零')
  })
  it('取消报废不提交，已报废记录也不再提供报废', async () => {
    mocks.prompt.mockRejectedValue('cancel')
    const w = render(); const s = state(w); await flushPromises()
    mocks.detail.mockResolvedValue({ data: validDetail() })
    await s.voidBatch({ batchId: 9, status: 'AVAILABLE' })
    expect(mocks.update).not.toHaveBeenCalled()
    mocks.prompt.mockClear(); mocks.detail.mockClear()
    await s.voidBatch({ batchId: 9, status: 'VOID' })
    expect(mocks.prompt).not.toHaveBeenCalled()
    expect(mocks.detail).not.toHaveBeenCalled()
  })
  it('详情弹窗始终只读，所有状态均不提供报废入口', async () => {
    mocks.detail.mockResolvedValue({ data: validDetail({ status: 'AVAILABLE' }) })
    const w = render(); const s = state(w)
    await s.open({ batchId: 9, status: 'AVAILABLE' } as any, true); await flushPromises()
    expect(s.currentStatus).toBe('AVAILABLE')
    expect(w.findAll('button').some(button => button.text() === '报废')).toBe(false)
    mocks.detail.mockResolvedValue({ data: validDetail({ status: 'VOID' }) })
    await s.open({ batchId: 9, status: 'VOID' } as any, true); await flushPromises()
    expect(s.currentStatus).toBe('VOID')
    expect(w.findAll('button').some(button => button.text() === '报废')).toBe(false)
  })
})

describe('油墨调配撤销与报废分离（dev-20261216-011）', () => {
  it('状态枚举区分撤销与报废', () => {
    expect(InkBatchStatusEnum.getLabel(InkBatchStatusEnum.CANCELLED.value)).toBe('撤销')
    expect(InkBatchStatusEnum.getLabel(InkBatchStatusEnum.VOID.value)).toBe('报废')
  })

  it('列表行按钮：未领用可撤销，报废与撤销/报废互斥，已撤销/已报废不能再编辑', async () => {
    const labelsFor = async (status: string) => {
      const w = render(undefined, { batchId: 9, status })
      await flushPromises()
      return w.findAll('button').map(button => button.text())
    }
    const available = await labelsFor(InkBatchStatusEnum.AVAILABLE.value)
    expect(available).toContain('撤销调配')
    expect(available).toContain('报废')
    expect(available).toContain('编辑')

    const exhausted = await labelsFor(InkBatchStatusEnum.EXHAUSTED.value)
    expect(exhausted).not.toContain('撤销调配')
    expect(exhausted).toContain('报废')

    for (const status of [InkBatchStatusEnum.VOID.value, InkBatchStatusEnum.CANCELLED.value]) {
      const labels = await labelsFor(status)
      expect(labels).not.toContain('撤销调配')
      expect(labels).not.toContain('报废')
      expect(labels).not.toContain('编辑')
      expect(labels).toContain('复制调配')
    }
  })

  it('详情弹窗只读展示状态与原因，撤销和报废通过列表进入', async () => {
    const w = render(); const s = state(w)
    mocks.detail.mockResolvedValue({ data: validDetail({ status: InkBatchStatusEnum.AVAILABLE.value }) })
    await s.open({ batchId: 9, status: InkBatchStatusEnum.AVAILABLE.value } as any, true); await flushPromises()
    const labels = w.findAll('button').map(button => button.text())
    expect(labels).not.toContain('撤销调配')
    expect(labels).not.toContain('报废')
    expect(labels).not.toContain('保存')
    expect(s.currentStatusAlert).toBeNull()

    mocks.detail.mockResolvedValue({ data: validDetail({
      status: InkBatchStatusEnum.CANCELLED.value,
      history: [{ by: '张三', at: '2026-12-16T10:00:00', reason: '未领用撤销' }],
    }) })
    await s.open({ batchId: 9, status: InkBatchStatusEnum.CANCELLED.value } as any, true); await flushPromises()
    expect(w.findAll('button').some(button => button.text() === '撤销调配')).toBe(false)
    expect(w.findAll('button').some(button => button.text() === '报废')).toBe(false)
    expect(s.currentStatusAlert).toMatchObject({ type: 'warning' })
    expect(s.currentStatusAlert.title).toContain('撤销')
    expect(s.currentStatusAlert.title).toContain('未领用撤销')

    mocks.detail.mockResolvedValue({ data: validDetail({
      status: InkBatchStatusEnum.VOID.value,
      history: [{ by: '张三', at: '2026-12-16T10:00:00', reason: '色号调错' }],
    }) })
    await s.open({ batchId: 9, status: InkBatchStatusEnum.VOID.value } as any, true); await flushPromises()
    expect(s.currentStatusAlert).toMatchObject({ type: 'error' })
    expect(s.currentStatusAlert.title).toContain('报废')
    expect(s.currentStatusAlert.title).toContain('色号调错')
  })

  it('撤销调配带原因调用 cancel，已撤销/已报废不重复提交', async () => {
    const w = render(); const s = state(w); await flushPromises()
    mocks.prompt.mockResolvedValue({ value: '  调错了  ' })
    mocks.cancel.mockResolvedValue({ data: validDetail({ status: InkBatchStatusEnum.CANCELLED.value }) })
    await s.cancelBatch({ batchId: 9, status: InkBatchStatusEnum.AVAILABLE.value })
    expect(mocks.prompt).toHaveBeenCalled()
    expect(mocks.cancel).toHaveBeenCalledWith(9, '调错了')
    expect(mocks.update).not.toHaveBeenCalled()
    expect(mocks.message.success).toHaveBeenCalledWith('调配记录已撤销，原料与油墨结存已红冲')

    mocks.prompt.mockClear(); mocks.cancel.mockClear(); mocks.message.info.mockClear(); mocks.message.warning.mockClear()
    await s.cancelBatch({ batchId: 9, status: InkBatchStatusEnum.CANCELLED.value })
    expect(mocks.prompt).not.toHaveBeenCalled()
    expect(mocks.cancel).not.toHaveBeenCalled()
    expect(mocks.message.info).toHaveBeenCalledWith('该调配记录已撤销')

    await s.cancelBatch({ batchId: 9, status: InkBatchStatusEnum.VOID.value })
    expect(mocks.prompt).not.toHaveBeenCalled()
    expect(mocks.cancel).not.toHaveBeenCalled()
    expect(mocks.message.warning).toHaveBeenCalledWith('只有未领用的可用调配单才能撤销调配')
  })
})

describe('油墨原料改公共物料选择器（dev-20261216-005）', () => {
  it('原料列使用 MaterialSelector：固定 INK、用油墨编辑权限，绑定行物料', async () => {
    const row = { materialId: 55, name: '绑定物料' }
    const w = render(row); const s = state(w); await s.open(); await flushPromises()
    const selector = w.findComponent({ name: 'MaterialSelector' })
    expect(selector.exists()).toBe(true)
    expect(selector.props('materialMeta')).toBe('INK')
    expect(selector.props('createPermissions')).toEqual(['ink:edit'])
    expect(selector.props('materialId')).toBe(55)
    expect(selector.props('materialName')).toBe('绑定物料')
    expect(s.fetchMaterials).toBeUndefined()
    expect(s.searchMaterials).toBeUndefined()
  })

  it('选物料回填 materialId 与名称，清空同时清掉两者', async () => {
    const row = { name: '', weight: 1 } as Record<string, any>
    const w = render(row); const s = state(w); await s.open(); await flushPromises()
    const selector = w.findComponent({ name: 'MaterialSelector' })
    selector.vm.$emit('select', { materialId: 31, materialName: '红墨', materialMeta: 'INK' })
    await nextTick()
    expect(row).toMatchObject({ materialId: 31, name: '红墨' })
    selector.vm.$emit('clear')
    await nextTick()
    expect(row.name).toBe('')
    expect(row.materialId).toBeUndefined()
  })

  it('选物料后保存提交 materialId，重量合计仍按原料合计展示', async () => {
    const w = render(); const s = state(w); await s.open(); await flushPromises()
    Object.assign(s.form, {
      tankNo: 'QA010', locationId: 10, colorNo: 'C1', worker: '测试员', mixedDate: '2026-12-03',
      materials: [{ materialId: 31, name: '红墨', weight: 1.5 }, { materialId: 32, name: '白墨', weight: 2.25 }],
    })
    await nextTick()
    expect(s.materialTotal).toBe(3.75)
    await s.save()
    expect(mocks.create).toHaveBeenCalledWith(expect.objectContaining({
      materials: [
        { materialId: 31, name: '红墨', weight: 1.5 },
        { materialId: 32, name: '白墨', weight: 2.25 },
      ],
    }))
  })

  it('原料只填名称没有 materialId 时保存被拒', async () => {
    const w = render(); const s = state(w); await s.open(); await flushPromises()
    Object.assign(s.form, {
      tankNo: 'QA010', locationId: 10, colorNo: 'C1', worker: '测试员', mixedDate: '2026-12-03',
      materials: [{ name: '手输原料', weight: 1 }],
    })
    await s.save()
    expect(mocks.create).not.toHaveBeenCalled()
    expect(mocks.mixCreate).not.toHaveBeenCalled()
    expect(mocks.message.warning).toHaveBeenCalledWith('原料明细必须选择物料：请从物料选择器选择油墨物料，或先新建物料，不能只填写名称')
  })

  it('新建物料入口带关键词与 INK 预设，建档成功后回填 materialId 与名称', async () => {
    const row = { name: '', weight: 1 } as Record<string, any>
    const w = render(row); const s = state(w); await s.open(); await flushPromises()
    s.form.materials = [row]
    await nextTick()
    const selector = w.findComponent({ name: 'MaterialSelector' })
    selector.vm.$emit('create', '红墨')
    await nextTick()
    const dialog = w.findComponent({ name: 'MaterialFormDialog' })
    expect(dialog.exists()).toBe(true)
    expect(dialog.props('modelValue')).toBe(true)
    expect(dialog.props('presetData')).toEqual({ materialName: '红墨', materialMeta: 'INK' })
    expect(dialog.props('scope')).toBe('INK')
    expect(dialog.props('quickInk')).toBe(true)
    dialog.vm.$emit('success', { materialId: 77, materialName: '红墨-新档', unit: 'KG' })
    await nextTick()
    expect(row).toMatchObject({ materialId: 77, name: '红墨-新档' })
  })
})

describe('油墨调配自动扣原料与缺料提示（dev-20261216-008）', () => {
  it('原料行按物料一次性批量查询 WH-RAW 可用量，缺料行即时标红并提示缺多少', async () => {
    mocks.rawStock.mockResolvedValue({ data: [{ materialId: 31, materialCode: 'INK-001', materialName: '红墨', unit: 'G', available: 1, supported: true }] })
    const w = render(); const s = state(w); await s.open(); await flushPromises()
    s.form.materials = [{ materialId: 31, name: '红墨', weight: 2.5 }]
    await flushPromises()
    expect(mocks.rawStock).toHaveBeenCalledTimes(1)
    expect(mocks.rawStock).toHaveBeenCalledWith([31])
    const row = s.form.materials[0]
    expect(s.materialShort(row)).toBe(true)
    expect(s.materialStockText(row)).toContain('可用 1.000 g')
    expect(s.materialStockText(row)).toContain('缺 1.500 g')
    expect(s.materialRowClass({ row })).toBe('material-shortage-row')
    s.form.materials = [{ materialId: 31, name: '红墨', weight: 0.5 }]
    await nextTick(); await flushPromises()
    expect(mocks.rawStock).toHaveBeenCalledTimes(1)
    expect(s.materialShort(s.form.materials[0])).toBe(false)
    expect(s.materialRowClass({ row: s.form.materials[0] })).toBe('')
  })

  it('打开详情一次查询所有原料可用量，不按行重复请求', async () => {
    mocks.detail.mockResolvedValue({ data: validDetail({ materials: [{ materialId: 31, name: '红墨', weight: 1 }, { materialId: 32, name: '白墨', weight: 2 }] }) })
    const w = render(); const s = state(w); await s.open({ batchId: 9 } as any, true); await flushPromises()
    expect(mocks.rawStock).toHaveBeenCalledTimes(1)
    expect(mocks.rawStock).toHaveBeenCalledWith([31, 32])
  })

  it('保存前缺料校验阻止提交并提示缺哪种料、缺多少', async () => {
    mocks.rawStock.mockResolvedValue({ data: [{ materialId: 31, materialCode: 'INK-001', materialName: '红墨', unit: 'G', available: 1, supported: true }] })
    const w = render(); const s = state(w); await s.open(); await flushPromises()
    Object.assign(s.form, {
      tankNo: 'QA010', locationId: 10, colorNo: 'C1', worker: '测试员', mixedDate: '2026-12-03',
      materials: [{ materialId: 31, name: '红墨', weight: 2 }],
    })
    await flushPromises()
    await s.save()
    expect(mocks.create).not.toHaveBeenCalled()
    expect(mocks.message.warning).toHaveBeenCalledWith(expect.stringContaining('原料库存不足'))
    expect(mocks.message.warning.mock.calls.at(-1)?.[0]).toContain('缺 1.000 g')
  })

  it('非克单位原料标红并阻止保存，提示仅支持克', async () => {
    mocks.rawStock.mockResolvedValue({ data: [{ materialId: 32, materialCode: 'INK-002', materialName: '白墨', unit: 'KG', available: 5, supported: false, message: '原料单位为KG，调配仅支持按克（G）扣减' }] })
    const w = render(); const s = state(w); await s.open(); await flushPromises()
    Object.assign(s.form, {
      tankNo: 'QA010', locationId: 10, colorNo: 'C1', worker: '测试员', mixedDate: '2026-12-03',
      materials: [{ materialId: 32, name: '白墨', weight: 1 }],
    })
    await flushPromises()
    expect(s.materialShort(s.form.materials[0])).toBe(true)
    expect(s.materialStockText(s.form.materials[0])).toContain('仅支持按克')
    await s.save()
    expect(mocks.create).not.toHaveBeenCalled()
    expect(mocks.message.warning).toHaveBeenCalledWith(expect.stringContaining('仅支持按克'))
  })

  it('保存接口返回缺料时在弹窗内保留提示，页面不重复弹错', async () => {
    mocks.rawStock.mockResolvedValue({ data: [{ materialId: 31, materialName: '红墨', unit: 'G', available: 10, supported: true }] })
    mocks.create.mockRejectedValueOnce(new Error('原料库存不足：红墨 缺 2.000 g'))
    const w = render(); const s = state(w); await s.open(); await flushPromises()
    Object.assign(s.form, {
      tankNo: 'QA010', locationId: 10, colorNo: 'C1', worker: '测试员', mixedDate: '2026-12-03',
      materials: [{ materialId: 31, name: '红墨', weight: 2 }],
    })
    await flushPromises()
    await s.save()
    expect(mocks.create).toHaveBeenCalled()
    expect(s.stockError).toContain('原料库存不足')
    expect(mocks.message.error).not.toHaveBeenCalled()
  })
})

describe('油墨调配页面布局与交互（dev-20261216-022）', () => {
  it('重置同时清除关键词、产品与地址筛选，并从第一页查询', async () => {
    mocks.route.query = { colorNo: 'RED', productId: '3', productName: '产品三', sourceNo: 'KEEP' }
    const w = render()
    await flushPromises()
    const s = state(w)
    s.page = 3
    const reset = w.findAll('button').find((button) => button.text() === '重置')!
    await reset.trigger('click')
    await flushPromises()
    expect(s.keyword).toBe('')
    expect(s.productFilter).toBeUndefined()
    expect(s.page).toBe(1)
    expect(mocks.router.replace).toHaveBeenLastCalledWith({ query: { sourceNo: 'KEEP' } })
    expect(mocks.list).toHaveBeenLastCalledWith(
      expect.objectContaining({ keyword: '', productId: undefined, pageNum: 1 })
    )
  })

  it('列表合并展示产品和调配信息，位置与小格分开，菜单保留复制与危险操作', async () => {
    const row = validDetail({
      colorSample: '#C8102E',
      tankNo: 'KB-R01L01B03',
      slotNo: 1,
      productName: '产品三',
      machineType: 'M-003',
      remainingGrams: 140,
    })
    const w = render(undefined, row)
    await flushPromises()
    expect(w.find('.location-code').text()).toBe('KB-R01L01B03')
    expect(w.text()).toContain('小格 1')
    expect(w.text()).toContain('产品三')
    expect(w.text()).toContain('M-003')
    expect(w.find('.balance-value').text()).toBe('140')
    expect(w.find('.list-swatch').attributes('style')).toContain(
      'background-color: rgb(200, 16, 46)'
    )
    const more = w.find('.row-more')
    expect(more.text()).toContain('复制调配')
    expect(more.text()).toContain('撤销调配')
    expect(more.text()).toContain('报废')
    const copyButton = more.findAll('button').find((button) => button.text() === '复制调配')!
    mocks.detail.mockResolvedValue({ data: row })
    await copyButton.trigger('click')
    await flushPromises()
    expect(state(w).editingId).toBeUndefined()
    expect(state(w).form.locationId).toBeUndefined()
    expect(state(w).form.materials).toEqual(row.materials)
  })

  it('底部摘要实时展示计划量与原料合计；详情保留来源且没有写操作', async () => {
    const w = render()
    const s = state(w)
    await s.open()
    await flushPromises()
    s.form.plannedGrams = 100
    s.form.materials = [{ materialId: 1, name: '白墨', weight: 80 }]
    await nextTick()
    expect(w.find('.save-overview').text()).toContain('100 g')
    expect(w.find('.save-overview').text()).toContain('80 g')
    mocks.detail.mockResolvedValue({
      data: validDetail({
        sourceType: InkSourceTypeEnum.PRODUCTION_ORDER.value,
        sourceNo: 'MO-001',
        sourceProcess: '正印',
      }),
    })
    await s.open({ batchId: 9 } as any, true)
    await flushPromises()
    expect(w.find('.source-info').text()).toContain('生产工单')
    expect(w.find('.source-info').text()).toContain('MO-001')
    const footerLabels = w
      .find('.dialog-actions')
      .findAll('button')
      .map((button) => button.text())
    expect(footerLabels).toEqual(['关闭'])
    await s.save()
    expect(mocks.update).not.toHaveBeenCalled()
    expect(mocks.create).not.toHaveBeenCalled()
  })
})
