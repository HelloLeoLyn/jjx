import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, shallowMount } from '@vue/test-utils'
import { nextTick } from 'vue'
import Picker from '../DemandLinePicker.vue'

const mocks = vi.hoisted(() => ({
  openLines: vi.fn(),
  message: { error: vi.fn(), warning: vi.fn(), success: vi.fn() },
}))
vi.mock('@/api/engineering/inkDemand', () => ({ inkDemandApi: { openLines: mocks.openLines } }))
vi.mock('element-plus', async (original) => ({
  ...(await original<typeof import('element-plus')>()),
  ElMessage: mocks.message,
}))

const line = (lineId: number, colorNo: string, remainingGrams: number) => ({
  lineId,
  demandId: lineId,
  demandNo: `INK-DEMAND-2612-000${lineId}`,
  sourceType: 'MANUAL',
  sourceNo: '',
  status: 'OPEN',
  colorNo,
  demandGrams: remainingGrams + 2,
  postedGrams: 2,
  remainingGrams,
})
const rows = [line(1, 'C1', 8), line(2, 'C1', 4), line(3, 'C2', 6)]
const wrappers: ReturnType<typeof shallowMount>[] = []
const state = (w: ReturnType<typeof shallowMount>) => (w.vm as any).$.setupState

function render(props: Record<string, unknown> = {}) {
  const w = shallowMount(Picker, {
    props: { modelValue: true, ...props },
    global: {
      directives: { loading: () => {} },
      stubs: {
        AppDialog: {
          props: ['modelValue'],
          emits: ['update:modelValue'],
          template: '<section><slot /><slot name="footer" /></section>',
        },
      },
    },
  })
  wrappers.push(w)
  return w
}
const errorAlerts = (w: ReturnType<typeof shallowMount>) =>
  w.findAllComponents({ name: 'ElAlert' }).filter((alert) => alert.props('type') === 'error')

beforeEach(() => {
  vi.clearAllMocks()
  mocks.openLines.mockResolvedValue({ data: rows })
})
afterEach(() => wrappers.splice(0).forEach((w) => w.unmount()))

describe('共用消耗需求选择器', () => {
  it('候选只取 openLines；未传色号时查询全部并在勾选后锁定色号', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    expect(mocks.openLines).toHaveBeenCalledTimes(1)
    expect(mocks.openLines).toHaveBeenCalledWith(undefined)
    expect(s.rows.map((row: any) => row.lineId)).toEqual([1, 2, 3])
    expect(s.lockedColor).toBe('')
  })

  it('表头全选只选当前色号，建议克数按未领用量汇总', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    s.toggleAll()
    expect(s.selectedIds).toEqual([1, 2])
    expect(s.lockedColor).toBe('C1')
    expect(s.selectedRows.every((row: any) => row.colorNo === 'C1')).toBe(true)
    expect(s.suggestedGrams).toBe(12)
    expect(s.suggestedText).toBe('12.000')
    expect(s.allSelected).toBe(true)
  })

  it('锁定色号后异色行置灰，点击也不能勾选', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    s.toggle(s.rows[0])
    expect(s.isDisabled(s.rows[1])).toBe(false)
    expect(s.isDisabled(s.rows[2])).toBe(true)
    s.toggle(s.rows[2])
    expect(s.selectedIds).toEqual([1])
  })

  it('勾选集合混入异色行时自动剔除，只提示一次且不弹 toast', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    s.applySelection([s.rows[0], s.rows[2], s.rows[0]])
    await nextTick()
    expect(s.selectedIds).toEqual([1])
    expect(s.notice).toContain('已自动剔除 1 行异色号需求')
    expect(errorAlerts(w)).toHaveLength(1)
    expect(mocks.message.error).not.toHaveBeenCalled()
    s.toggle(s.rows[1])
    expect(s.notice).toBe('')
  })

  it('父级传入色号时按该色号过滤，全选只落在该色号', async () => {
    mocks.openLines.mockResolvedValue({ data: [rows[2]] })
    const w = render({ colorNo: 'c2' })
    await flushPromises()
    const s = state(w)
    expect(mocks.openLines).toHaveBeenCalledWith('C2')
    expect(s.lockedColor).toBe('C2')
    s.toggleAll()
    expect(s.selectedIds).toEqual([3])
  })

  it('单选模式只保留最后勾选的一行，表头全选不生效', async () => {
    const w = render({ single: true })
    await flushPromises()
    const s = state(w)
    s.toggle(s.rows[0])
    s.toggle(s.rows[2])
    expect(s.selectedIds).toEqual([3])
    s.toggleAll()
    expect(s.selectedIds).toEqual([3])
  })

  it('确认输出 colorNo/lineIds/suggestedGrams/lines 并关闭弹窗', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    s.toggle(s.rows[0])
    s.toggle(s.rows[1])
    s.confirm()
    const payload = w.emitted('confirm')![0][0] as any
    expect(payload.colorNo).toBe('C1')
    expect(payload.lineIds).toEqual([1, 2])
    expect(payload.suggestedGrams).toBe(12)
    expect(payload.lines.map((row: any) => row.lineId)).toEqual([1, 2])
    expect(w.emitted('update:modelValue')![0]).toEqual([false])
  })

  it('重新打开重新取候选并清空上次勾选', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    s.toggle(s.rows[0])
    await w.setProps({ modelValue: false })
    await w.setProps({ modelValue: true })
    await flushPromises()
    expect(mocks.openLines).toHaveBeenCalledTimes(2)
    expect(s.selectedIds).toEqual([])
    expect(s.lockedColor).toBe('')
  })
})
