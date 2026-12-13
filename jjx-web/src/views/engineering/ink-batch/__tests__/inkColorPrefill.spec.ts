import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, shallowMount } from '@vue/test-utils'
import { nextTick } from 'vue'
import InkBatchPage from '../index.vue'
import { InkSourceTypeEnum } from '@/enums/product/inkBatch'

const mocks = vi.hoisted(() => ({
  route: { query: {} as Record<string, string> },
  router: { push: vi.fn(), replace: vi.fn() },
  samples: vi.fn(), list: vi.fn(), detail: vi.fn(), create: vi.fn(), update: vi.fn(), locations: vi.fn(), styles: vi.fn(), productInfo: vi.fn(),
  mixCreate: vi.fn(),
  openLines: vi.fn(),
  message: { warning: vi.fn(), error: vi.fn(), success: vi.fn() },
}))
vi.mock('vue-router', async original => ({ ...(await original<typeof import('vue-router')>()), useRoute: () => mocks.route, useRouter: () => mocks.router }))
vi.mock('@/store/modules/user', () => ({ useUserStore: () => ({ hasPermission: () => true, nickName: '张三', userName: 'zhangsan' }) }))
vi.mock('@/api/engineering/colorSample', () => ({ colorSampleApi: { list: mocks.samples } }))
vi.mock('@/api/engineering/inkBatch', () => ({ inkBatchApi: { list: mocks.list, detail: mocks.detail, create: mocks.create, update: mocks.update, locations: mocks.locations } }))
vi.mock('@/api/engineering/inkDemand', () => ({ inkDemandApi: { mixCreate: mocks.mixCreate, openLines: mocks.openLines } }))
vi.mock('@/api/inventory/material', () => ({ materialApi: { search: vi.fn() } }))
vi.mock('@/api/product/film', () => ({ filmModelApi: { styles: mocks.styles } }))
vi.mock('@/api/product', () => ({ productApi: { info: mocks.productInfo } }))
vi.mock('@/components/Selector/ProductSelector.vue', () => ({ default: { template: '<div/>' } }))
vi.mock('@/components/printing/ColorCodePicker.vue', () => ({ default: { name: 'ColorCodePicker', props: ['modelValue'], emits: ['update:modelValue', 'pick'], template: '<div class="test-color-picker"/>' } }))
vi.mock('element-plus', async original => ({ ...(await original<typeof import('element-plus')>()), ElMessage: mocks.message }))
const wrappers: ReturnType<typeof shallowMount>[] = []
function render() {
  const w = shallowMount(InkBatchPage, { global: {
    renderStubDefaultSlot: true, directives: { loading: () => {} },
    stubs: {
      ElDialog: { props: ['modelValue'], emits: ['closed'], template: '<section v-if="modelValue" data-dialog><slot/><slot name="footer"/></section>' },
      ElCard: { template: '<article><slot name="header"/><slot/></article>' },
      ElFormItem: { props: ['label'], template: '<label :data-field="label"><slot/></label>' },
      ElInput: { props: ['modelValue', 'disabled'], emits: ['update:modelValue'], template: '<input :value="modelValue" :disabled="disabled" @input="$emit(\'update:modelValue\', $event.target.value)" />' },
      ElButton: { emits: ['click'], template: '<button @click="$emit(\'click\')"><slot/></button>' },
      ElTableColumn: { template: '<span/>' },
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
beforeEach(() => {
  vi.clearAllMocks(); mocks.route.query = {}
  mocks.samples.mockReset().mockResolvedValue({ data: [{ code: 'RED', hex: '#C8102E' }] })
  mocks.list.mockReset().mockResolvedValue({ data: { records: [], total: 0 } })
  mocks.create.mockReset().mockResolvedValue({ data: {} })
  mocks.mixCreate.mockReset().mockResolvedValue({ data: { batchId: 9, replayed: false } })
  mocks.openLines.mockReset().mockResolvedValue({ data: [] })
  mocks.detail.mockReset()
  mocks.locations.mockReset().mockResolvedValue({ data: ['A-1 油墨柜', 'B-2 层板'] })
  mocks.productInfo.mockReset().mockResolvedValue({ data: { productId: 3, productCode: 'P003', productName: '产品三', machineModel: 'M-003' } })
})
afterEach(() => wrappers.splice(0).forEach(w => w.unmount()))

describe('油墨调配页面色号带出', () => {
  it.each([false, true])('详情带派生字段时编辑/复制=%s保留配方显示，并提交正确版本和来源', async copying => {
    const detail = {
      batchId: 9, revision: 4, batchNo: 'INK-2612-0009', tankNo: 'T1', colorNo: 'RED',
      colorSample: '#C8102E', colorSampleNote: '签样说明', machineType: 'M1', productId: 3,
      productName: '显示名', totalGrams: 4, location: '旧位置', solvent: '溶剂说明',
      worker: '原调墨员', mixedDate: '2026-12-01', remainingGrams: 3, status: 'AVAILABLE',
      sourceType: InkSourceTypeEnum.WORK_SPEC.value, sourceId: 15, sourceNo: 'SPEC-15', sourceProcess: '丝印',
      materials: [{ materialId: 11, name: '红墨', weight: 1, percentage: 25 }, { name: '白墨', weight: 3, percentage: 75 }],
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
    } else {
      expect(s.form.expectedRevision).toBe(4)
      s.form.reason = '修正剩余量'
    }
    await s.save()
    const sent = copying ? mocks.create.mock.calls[0][0] : mocks.update.mock.calls[0][1]
    expect(sent).toMatchObject({
      colorSample: '#C8102E', colorSampleNote: '签样说明', sourceId: 15, sourceNo: 'SPEC-15',
      materials: detail.materials,
    })
    if (copying) {
      expect(mocks.update).not.toHaveBeenCalled()
      expect(sent).toMatchObject({ tankNo: 'T2', worker: '张三', remainingGrams: 0 })
      expect(sent.expectedRevision).toBeUndefined()
    } else {
      expect(mocks.create).not.toHaveBeenCalled()
      expect(mocks.update).toHaveBeenCalledWith(9, expect.objectContaining({ expectedRevision: 4, reason: '修正剩余量' }))
    }
    expect(mocks.message.error).not.toHaveBeenCalled()
    expect(mocks.message.success).toHaveBeenCalledWith('调配记录已保存')
  })

  it('色号查色位于新建调配右侧，点击仅打开独立弹窗', async () => {
    const w = render(); await flushPromises()
    const buttons = w.findAll('button')
    const createIndex = buttons.findIndex(button => button.text() === '新建调配')
    expect(buttons[createIndex + 1].text()).toBe('色号查色')
    await buttons[createIndex + 1].trigger('click'); await flushPromises()
    expect(state(w).colorReferenceVisible).toBe(true)
    expect(state(w).visible).toBe(false)
    expect(mocks.create).not.toHaveBeenCalled()
    expect(mocks.update).not.toHaveBeenCalled()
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
    expect(w.find('[data-field="色样"] input').element).toHaveProperty('value', '#C8102E')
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
    await w.find('[data-field="色样"] input').setValue('客户样卡偏红')
    await w.find('[data-field="色样说明"] input').setValue(originalNote)
    pick(w, 'RED', '#c8102e'); await flushPromises()
    const note = originalNote ? `${originalNote}\n客户样卡偏红` : '客户样卡偏红'
    expect(s.form.colorSample).toBe('#c8102e'); expect(s.form.colorSampleNote).toBe(note)
    Object.assign(s.form, { tankNo: 'QA010', worker: '测试员', mixedDate: '2026-12-03' })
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
  it('色卡接口失败静默保留手输内容，仍可保存', async () => {
    mocks.samples.mockRejectedValue(new Error('offline'))
    const w = render(); const s = state(w); await s.open()
    Object.assign(s.form, { colorSample: '手输文字', colorSampleNote: '原说明', tankNo: 'QA010', worker: '测试员', mixedDate: '2026-12-03' })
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
    expect(w.find('.mix-tip').exists()).toBe(true)
    Object.assign(s.form, {
      tankNo: 'QA010',
      colorNo: 'RED',
      worker: '测试员',
      mixedDate: '2026-12-03',
      materials: [{ name: '原料一', weight: 12.5 }],
    })
    await s.save()
    expect(mocks.mixCreate).toHaveBeenCalledWith(
      expect.objectContaining({ colorNo: 'RED', tankNo: 'QA010' }),
      { requestId: 'mix-12345678', lineIds: [3, 4] }
    )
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
    expect(w.text()).toContain('参与 2 行，建议 14.000 g')
    Object.assign(s.form, { tankNo: 'QA010', worker: '测试员', mixedDate: '2026-12-03', materials: [{ name: '原料一', weight: 14 }] })
    await s.save()
    expect(mocks.mixCreate).toHaveBeenCalledWith(
      expect.objectContaining({ colorNo: 'RED', tankNo: 'QA010' }),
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
    expect(mocks.message.warning).toHaveBeenCalledWith('色号已变更，已清除所选需求；保存将按普通新建处理')
    Object.assign(s.form, { tankNo: 'QA010', worker: '测试员', mixedDate: '2026-12-03', materials: [{ name: '原料一', weight: 1 }] })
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
      tankNo: 'QA010',
      colorNo: 'C1',
      worker: '测试员',
      mixedDate: '2026-12-03',
      materials: [{ name: '原料一', weight: 1 }],
    })
    await s.save()
    expect(mocks.create).toHaveBeenCalled()
    expect(mocks.mixCreate).not.toHaveBeenCalled()
  })
  it('油墨位置使用受控选择器，停止读取最近自由文本；保存仅携带所选位置', async () => {
    const w = render(); const s = state(w); await s.open(); await flushPromises()
    const selector = w.findComponent({ name: 'InkLocationPicker' })
    expect(selector.exists()).toBe(true)
    expect(mocks.locations).not.toHaveBeenCalled()
    expect(w.findComponent({ name: 'StorageLocationSelect' }).exists()).toBe(false)
    selector.vm.$emit('update:modelValue', 'INK-A1')
    Object.assign(s.form, { colorNo: 'C1', worker: '测试员', mixedDate: '2026-12-03' })
    await s.save()
    expect(mocks.create).toHaveBeenCalledWith(expect.objectContaining({ tankNo: 'INK-A1' }))
    expect(mocks.create.mock.calls[0][0]).not.toHaveProperty('location')
  })
  it('剩余量只读展示派生值，不提供手工改数入口', async () => {
    const w = render(); const s = state(w); await s.open(); await flushPromises()
    const field = () => w.find('[data-field="剩余(g)"]')
    expect(field().find('input').attributes('disabled')).toBeDefined()
    s.form.materials = [{ name: '原料一', weight: 2 }, { name: '原料二', weight: 3 }]
    await nextTick()
    expect(s.displayRemainingText).toBe('5.000 g')
    expect(field().text()).toContain('账本派生值')
  })
  it('编辑时剩余量展示当前账本派生结存', async () => {
    mocks.detail.mockResolvedValue({ data: {
      batchId: 9, revision: 2, batchNo: 'INK-2612-0009', tankNo: 'T1', colorNo: 'C1', colorSample: '', machineType: '',
      solvent: '', worker: '测试员', mixedDate: '2026-12-01', remainingGrams: 1.25, status: 'AVAILABLE', materials: [{ name: '原料一', weight: 3 }],
    } })
    const w = render(); const s = state(w)
    await s.open({ batchId: 9 } as any); await flushPromises()
    expect(s.displayRemainingText).toBe('1.250 g')
  })
  it('详情显示只读调配单号', async () => {
    mocks.detail.mockResolvedValue({ data: {
      batchId: 9, revision: 1, batchNo: 'INK-2612-0009', tankNo: 'T1', colorNo: 'C1', colorSample: '', machineType: '',
      solvent: '', worker: '测试员', mixedDate: '2026-12-01', remainingGrams: 1, status: 'AVAILABLE', materials: [{ name: '原料一', weight: 1 }],
    } })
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
    expect(mocks.router.replace).toHaveBeenCalledWith({ query: { productId: 7, productName: '产品7' } })
    expect(mocks.list.mock.calls.at(-1)?.[0]).toMatchObject({ productId: 7 })
    s.clearProductFilter()
    expect(s.productFilter).toBeUndefined()
    expect(mocks.router.replace).toHaveBeenLastCalledWith({ query: {} })
    expect(mocks.list.mock.calls.at(-1)?.[0].productId).toBeUndefined()
  })

  it('选产品后机种由产品带出且只读，清空产品后恢复手工填写', async () => {
    const w = render(); const s = state(w); await s.open(); await flushPromises()
    const machineInput = () => w.find('[data-field="机种"] input')
    expect(machineInput().exists()).toBe(true)
    expect(machineInput().attributes('disabled')).toBeUndefined()
    s.form.productId = 3
    s.onProductChange(3, { productId: 3, productName: '产品三', machineModel: 'M-003' })
    await nextTick()
    expect(s.form.machineType).toBe('M-003')
    expect(machineInput().attributes('disabled')).toBeDefined()
    s.form.productId = null
    s.onProductChange(null, null)
    await nextTick()
    expect(s.form.machineType).toBe('')
    expect(machineInput().attributes('disabled')).toBeUndefined()
  })
})
