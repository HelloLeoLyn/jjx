import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, shallowMount } from '@vue/test-utils'
import Picker from '../components/InkLocationPicker.vue'
import Panel from '../components/InkLocationPanel.vue'
import Stock from '../index.vue'
import StockPanel from '../components/InkStockPanel.vue'
import { LocationStatusEnum } from '@/enums/inventory/LocationEnum'

const mocks = vi.hoisted(() => ({
  list: vi.fn(),
  legacy: vi.fn(),
  create: vi.fn(),
  update: vi.fn(),
  move: vi.fn(),
  status: vi.fn(),
  history: vi.fn(),
  confirm: vi.fn(),
  warning: vi.fn(),
  error: vi.fn(),
  success: vi.fn(),
}))
vi.mock('@/api/engineering/inkLocation', () => ({ inkLocationApi: mocks }))
vi.mock('element-plus', async (original) => ({
  ...(await original<typeof import('element-plus')>()),
  ElMessage: mocks,
  ElMessageBox: { confirm: mocks.confirm },
}))
const free = {
  locationId: 1,
  code: 'INK-A1',
  name: '第一位',
  area: 'A区',
  capacity: 1,
  status: LocationStatusEnum.NORMAL.value,
  enabled: true,
  free: true,
}
const occupied = {
  ...free,
  locationId: 2,
  code: 'INK-A2',
  free: false,
  batchId: 7,
  batchNo: 'INK-2612-0007',
  colorNo: 'C1',
  remainingGrams: 12,
  revision: 3,
}
const disabled = {
  ...free,
  locationId: 3,
  code: 'INK-A3',
  status: LocationStatusEnum.DISABLED.value,
  enabled: false,
}
const wrappers: ReturnType<typeof shallowMount>[] = []
function render(component: any, props = {}) {
  const w = shallowMount(component, {
    props,
    global: {
      renderStubDefaultSlot: true,
      directives: { loading: () => {}, hasPermi: () => {} },
      stubs: {
        AppDialog: { template: '<section><slot/><slot name="footer"/></section>' },
        ElTableColumn: { template: '<span />' },
      },
    },
  })
  wrappers.push(w)
  return w
}
const state = (w: ReturnType<typeof shallowMount>) => (w.vm as any).$.setupState
beforeEach(() => {
  vi.resetAllMocks()
  mocks.list.mockResolvedValue({
    data: { records: [free, occupied, disabled], total: 3, freeCount: 1 },
  })
  mocks.legacy.mockResolvedValue({ data: [] })
  mocks.history.mockResolvedValue({ data: [] })
  mocks.create.mockResolvedValue({})
  mocks.update.mockResolvedValue({})
  mocks.move.mockResolvedValue({})
  mocks.status.mockResolvedValue({})
  mocks.confirm.mockResolvedValue(true)
})
afterEach(() => wrappers.splice(0).forEach((w) => w.unmount()))
describe('受控油墨位置', () => {
  it('选择器只允许已建档启用空位，任意字符串/停用/已占用均不能选', async () => {
    const w = render(Picker)
    await flushPromises()
    const select = w.findComponent({ name: 'ElSelect' })
    expect(select.attributes('allow-create')).toBeUndefined()
    expect(mocks.list).toHaveBeenCalledWith({ keyword: undefined, availableOnly: true })
    for (const value of ['任意字符串', occupied.code, disabled.code])
      select.vm.$emit('update:modelValue', value)
    expect(w.emitted('update:modelValue')).toBeUndefined()
    select.vm.$emit('update:modelValue', free.code)
    expect(w.emitted('update:modelValue')).toEqual([[free.code]])
    expect(state(w).options).toEqual([free])
  })
  it('编辑时原位置只读回显，不得修改', async () => {
    const w = render(Picker, { modelValue: '历史位置', disabled: true })
    await flushPromises()
    expect(mocks.list).not.toHaveBeenCalled()
    w.findComponent({ name: 'ElSelect' }).vm.$emit('update:modelValue', free.code)
    expect(w.emitted('update:modelValue')).toBeUndefined()
    expect(w.findComponent({ name: 'ElOption' }).props('label')).toBe('历史位置')
  })
  it('选择器失败时清空选项且拒绝旧选项，重新展开可刷新', async () => {
    const w = render(Picker)
    await flushPromises()
    mocks.list.mockRejectedValueOnce(new Error('断网'))
    await state(w).search()
    expect(state(w).options).toEqual([])
    w.findComponent({ name: 'ElSelect' }).vm.$emit('update:modelValue', free.code)
    expect(w.emitted('update:modelValue')).toBeUndefined()
    w.findComponent({ name: 'ElSelect' }).vm.$emit('visible-change', true)
    await flushPromises()
    expect(state(w).options).toEqual([free])
  })
  it('库存页签与位置页签并列，007 库存页独立接入且默认展示', () => {
    const w = render(Stock)
    expect(w.findComponent(Panel).exists()).toBe(true)
    expect(w.findComponent(StockPanel).exists()).toBe(true)
    expect(w.findAllComponents({ name: 'ElTabPane' })).toHaveLength(2)
    expect((w.vm as any).$.setupState.tab).toBe('stock')
  })
  it('位置页显示占用、空位计数并可筛选空位', async () => {
    const w = render(Panel)
    await flushPromises()
    const s = state(w)
    expect(s.freeCount).toBe(1)
    expect(s.rows[1]).toMatchObject({ batchId: 7, colorNo: 'C1', remainingGrams: 12 })
    s.onlyFree = true
    expect(s.displayRows).toEqual([free])
    s.edit()
    Object.assign(s.form, { code: 'INK-B1', name: 'B1位', area: 'B区' })
    await s.save()
    expect(mocks.create).toHaveBeenCalledWith({ code: 'INK-B1', name: 'B1位', area: 'B区' })
    s.edit(free)
    s.form.name = '更名'
    await s.save()
    expect(mocks.update).toHaveBeenCalledWith(free.code, expect.objectContaining({ name: '更名' }))
  })
  it('移库只传目标、原版本和原因，既不新建批次也不提交重量/色号', async () => {
    const w = render(Panel)
    await flushPromises()
    const s = state(w)
    s.openMove(occupied)
    await s.move()
    expect(mocks.move).not.toHaveBeenCalled()
    Object.assign(s.moveForm, { toCode: free.code, reason: '  清理柜位  ' })
    await s.move()
    expect(mocks.move).toHaveBeenCalledWith(7, {
      toCode: free.code,
      expectedRevision: 3,
      reason: '清理柜位',
    })
    expect(mocks.create).not.toHaveBeenCalled()
    expect(mocks.update).not.toHaveBeenCalled()
    expect(s.moving).toBe(false)
  })
  it('旧文本归类使用原批次和版本，移库失败保留表单，空位历史可查', async () => {
    const w = render(Panel)
    await flushPromises()
    const s = state(w)
    s.openLegacy({ batchId: 9, batchNo: 'OLD', legacyText: '柜第二层', revision: 5 })
    s.moveForm.toCode = free.code
    mocks.move.mockRejectedValueOnce(new Error('位置被占用'))
    await s.move()
    expect(s.moving).toBe(true)
    expect(mocks.move).toHaveBeenCalledWith(9, {
      toCode: free.code,
      expectedRevision: 5,
      reason: '旧文本位置归类',
    })
    mocks.history.mockResolvedValueOnce({
      data: [
        { moveId: 1, fromCode: free.code, toCode: occupied.code, operator: '张三', reason: '移库' },
      ],
    })
    await s.showHistory(free.code)
    expect(s.historyRows[0].fromCode).toBe(free.code)
    expect(mocks.history).toHaveBeenCalledWith(free.code)
    await s.toggle(disabled)
    expect(mocks.status).toHaveBeenCalledWith(disabled.code, true)
  })
})
