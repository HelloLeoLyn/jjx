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

const line = (lineId: number, colorNo: string, mixableGrams: number, plannedGrams = 0) => ({
  lineId,
  demandId: lineId,
  demandNo: `INK-DEMAND-2612-000${lineId}`,
  sourceType: 'MANUAL',
  sourceNo: '',
  status: 'OPEN',
  colorNo,
  demandGrams: mixableGrams + plannedGrams + 2,
  postedGrams: 2,
  plannedGrams,
  remainingGrams: mixableGrams + plannedGrams,
  mixableGrams,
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
        ElTag: { template: '<span class="tag"><slot /></span>' },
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

describe('共用消耗需求选择器（按色号分组）', () => {
  it('候选只取 openLines；按色号分组并展示行数、可调配余量合计与全部展开', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    expect(mocks.openLines).toHaveBeenCalledTimes(1)
    expect(mocks.openLines).toHaveBeenCalledWith(undefined)
    expect(s.rows.map((row: any) => row.lineId)).toEqual([1, 2, 3])
    expect(s.lockedColor).toBe('')
    expect(
      s.groups.map((group: any) => [group.colorNo, group.rows.length, group.totalGrams])
    ).toEqual([
      ['C1', 2, 12],
      ['C2', 1, 6],
    ])
    expect(s.groups.every((group: any) => !group.allSelected && !group.indeterminate)).toBe(true)
    expect(s.isExpanded('C1')).toBe(true)
    expect(s.isExpanded('C2')).toBe(true)
    expect(w.findAll('.picker-group')).toHaveLength(2)
    expect(w.text()).toContain('C1')
    expect(w.text()).toContain('2 行')
    expect(w.text()).toContain('可调配余量合计 12.000 g')
  })

  it('色号分组按归一化大写合并', async () => {
    mocks.openLines.mockResolvedValue({ data: [line(7, ' c1 ', 2), line(8, 'C1', 3)] })
    const w = render()
    await flushPromises()
    const s = state(w)
    expect(s.groups.map((group: any) => group.colorNo)).toEqual(['C1'])
    expect(s.groups[0].rows.map((row: any) => row.lineId)).toEqual([7, 8])
    expect(s.groups[0].totalGrams).toBe(5)
  })

  it('勾选组头=选该组全部并锁定色号，其他组置灰', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    const group = (colorNo: string) => s.groups.find((item: any) => item.colorNo === colorNo)
    s.toggleGroup(group('C1'))
    await nextTick()
    expect(s.selectedIds).toEqual([1, 2])
    expect(s.lockedColor).toBe('C1')
    expect(group('C1').allSelected).toBe(true)
    expect(group('C1').indeterminate).toBe(false)
    expect(group('C2').disabled).toBe(true)
    expect(s.isDisabled(s.rows[2])).toBe(true)
    s.toggle(s.rows[2])
    s.toggleGroup(group('C2'))
    expect(s.selectedIds).toEqual([1, 2])
  })

  it('组内逐行勾选呈半选；撤到 0 解锁后可换组', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    const group = (colorNo: string) => s.groups.find((item: any) => item.colorNo === colorNo)
    s.toggleGroup(group('C1'))
    s.toggle(s.rows[0])
    await nextTick()
    expect(s.selectedIds).toEqual([2])
    expect(s.lockedColor).toBe('C1')
    expect(group('C1').indeterminate).toBe(true)
    expect(group('C1').allSelected).toBe(false)
    s.toggle(s.rows[1])
    await nextTick()
    expect(s.selectedIds).toEqual([])
    expect(s.lockedColor).toBe('')
    expect(group('C1').allSelected).toBe(false)
    expect(group('C1').indeterminate).toBe(false)
    expect(group('C2').disabled).toBe(false)
    s.toggleGroup(group('C2'))
    await nextTick()
    expect(s.selectedIds).toEqual([3])
    expect(s.lockedColor).toBe('C2')
    expect(group('C2').allSelected).toBe(true)
  })

  it('反例：不能同时选中两个色号；混入异色行自动剔除并提示一次', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    s.toggle(s.rows[0])
    s.toggle(s.rows[2])
    expect(s.selectedIds).toEqual([1])
    expect(s.isDisabled(s.rows[2])).toBe(true)
    s.applySelection([s.rows[0], s.rows[2], s.rows[0]])
    await nextTick()
    expect(s.selectedIds).toEqual([1])
    expect(s.notice).toContain('已自动剔除 1 行异色号需求')
    expect(errorAlerts(w)).toHaveLength(1)
    expect(mocks.message.error).not.toHaveBeenCalled()
  })

  it('组可按色号折叠/展开，折叠不改变已选集合', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    s.toggleGroup(s.groups[0])
    s.toggleExpanded('C1')
    await nextTick()
    expect(s.isExpanded('C1')).toBe(false)
    expect(s.isExpanded('C2')).toBe(true)
    expect(s.groups.map((group: any) => group.colorNo)).toEqual(['C1', 'C2'])
    expect(s.selectedIds).toEqual([1, 2])
    s.toggleExpanded('C1')
    expect(s.isExpanded('C1')).toBe(true)
  })

  it('顶部搜索按色号/需求单号过滤，不改已选集合与汇总', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    s.toggleGroup(s.groups.find((group: any) => group.colorNo === 'C1'))
    s.searchKeyword = 'INK-DEMAND-2612-0001'
    await nextTick()
    expect(s.groups.map((group: any) => [group.colorNo, group.rows.length])).toEqual([['C1', 1]])
    expect(s.groups[0].totalGrams).toBe(8)
    expect(s.selectedIds).toEqual([1, 2])
    expect(s.selectedRows.map((row: any) => row.lineId)).toEqual([1, 2])
    expect(s.suggestedGrams).toBe(12)
    // 已选行被过滤掉后仍保持锁定色号
    expect(s.lockedColor).toBe('C1')
    s.searchKeyword = 'ink-demand-2612-0003'
    await nextTick()
    expect(s.groups.map((group: any) => [group.colorNo, group.rows.length])).toEqual([['C2', 1]])
    expect(s.selectedIds).toEqual([1, 2])
    s.searchKeyword = 'c1'
    await nextTick()
    expect(s.groups.map((group: any) => [group.colorNo, group.rows.length])).toEqual([['C1', 2]])
    s.searchKeyword = 'no-such-line'
    await nextTick()
    expect(s.groups).toEqual([])
    expect(s.selectedIds).toEqual([1, 2])
    expect(s.suggestedGrams).toBe(12)
    s.searchKeyword = ''
    await nextTick()
    expect(s.groups.map((group: any) => group.colorNo)).toEqual(['C1', 'C2'])
  })

  it('父级传入 colorNo 时按该色号查询并锁定，只展开该组、其余折叠且置灰', async () => {
    mocks.openLines.mockResolvedValue({ data: rows })
    const w = render({ colorNo: 'c2' })
    await flushPromises()
    const s = state(w)
    expect(mocks.openLines).toHaveBeenCalledWith('C2')
    expect(s.lockedColor).toBe('C2')
    expect(s.groups.map((group: any) => group.colorNo)).toEqual(['C1', 'C2'])
    expect(s.isExpanded('C2')).toBe(true)
    expect(s.isExpanded('C1')).toBe(false)
    expect(s.groups.find((group: any) => group.colorNo === 'C1').disabled).toBe(true)
    expect(s.groups.find((group: any) => group.colorNo === 'C2').disabled).toBe(false)
    s.toggleGroup(s.groups.find((group: any) => group.colorNo === 'C1'))
    expect(s.selectedIds).toEqual([])
    s.toggleExpanded('C1')
    expect(s.isExpanded('C1')).toBe(true)
    s.toggleGroup(s.groups.find((group: any) => group.colorNo === 'C2'))
    expect(s.selectedIds).toEqual([3])
    expect(s.lockedColor).toBe('C2')
  })

  it('single 模式组头复选框禁用、只能逐行点选并可改选其他色号行', async () => {
    const w = render({ single: true })
    await flushPromises()
    const s = state(w)
    expect(s.groups.every((group: any) => group.disabled)).toBe(true)
    s.toggleGroup(s.groups[0])
    expect(s.selectedIds).toEqual([])
    s.toggle(s.rows[0])
    expect(s.selectedIds).toEqual([1])
    s.toggle(s.rows[2])
    expect(s.selectedIds).toEqual([3])
    expect(s.lockedColor).toBe('C2')
    s.toggleGroup(s.groups[1])
    expect(s.selectedIds).toEqual([3])
  })

  it('组选受 100 行上限约束', async () => {
    const many = Array.from({ length: 101 }, (_, index) => line(index + 1, 'C9', 1))
    mocks.openLines.mockResolvedValue({ data: many })
    const w = render()
    await flushPromises()
    const s = state(w)
    s.toggleGroup(s.groups[0])
    await nextTick()
    expect(s.selectedIds).toHaveLength(100)
    expect(s.lockedColor).toBe('C9')
    expect(s.groups[0].allSelected).toBe(false)
    expect(s.groups[0].indeterminate).toBe(true)
  })

  it('确认输出 colorNo/lineIds/suggestedGrams/lines 并关闭弹窗', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    s.toggleGroup(s.groups.find((group: any) => group.colorNo === 'C1'))
    s.confirm()
    const payload = w.emitted('confirm')![0][0] as any
    expect(payload.colorNo).toBe('C1')
    expect(payload.lineIds).toEqual([1, 2])
    expect(payload.suggestedGrams).toBe(12)
    expect(payload.lines.map((row: any) => row.lineId)).toEqual([1, 2])
    expect(w.emitted('update:modelValue')![0]).toEqual([false])
  })

  it('重新打开重新取候选并清空上次勾选与搜索', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    s.toggleGroup(s.groups.find((group: any) => group.colorNo === 'C1'))
    s.searchKeyword = 'C1'
    await w.setProps({ modelValue: false })
    await w.setProps({ modelValue: true })
    await flushPromises()
    expect(mocks.openLines).toHaveBeenCalledTimes(2)
    expect(s.selectedIds).toEqual([])
    expect(s.lockedColor).toBe('')
    expect(s.searchKeyword).toBe('')
    expect(s.groups.map((group: any) => group.colorNo)).toEqual(['C1', 'C2'])
  })
  it('已调配待领用占满的行置灰不可选，组选跳过且组头合计只算可调配余量', async () => {
    mocks.openLines.mockResolvedValue({ data: [line(1, 'C1', 0, 4), line(2, 'C1', 5)] })
    const w = render()
    await flushPromises()
    const s = state(w)
    expect(s.isDisabled(s.rows[0])).toBe(true)
    expect(s.isDisabled(s.rows[1])).toBe(false)
    expect(s.groups[0].totalGrams).toBe(5)
    expect(s.groups[0].selectableCount).toBe(1)
    s.toggle(s.rows[0])
    expect(s.selectedIds).toEqual([])
    s.toggleGroup(s.groups[0])
    await nextTick()
    expect(s.selectedIds).toEqual([2])
    expect(s.groups[0].allSelected).toBe(true)
    expect(s.suggestedGrams).toBe(5)
  })

  it('整组可调配余量均为0时组头禁用，逐行/组选都跳过', async () => {
    mocks.openLines.mockResolvedValue({ data: [line(1, 'C1', 0, 3), line(2, 'C1', 0, 2)] })
    const w = render()
    await flushPromises()
    const s = state(w)
    expect(s.groups[0].disabled).toBe(true)
    expect(s.groups[0].totalGrams).toBe(0)
    expect(s.groups[0].selectableCount).toBe(0)
    s.toggleGroup(s.groups[0])
    s.toggle(s.rows[0])
    expect(s.selectedIds).toEqual([])
  })

  it('single 模式仍禁选可调配余量<=0 的行', async () => {
    mocks.openLines.mockResolvedValue({ data: [line(1, 'C1', 0, 4), line(2, 'C1', 3)] })
    const w = render({ single: true })
    await flushPromises()
    const s = state(w)
    s.toggle(s.rows[0])
    expect(s.isDisabled(s.rows[0])).toBe(true)
    expect(s.selectedIds).toEqual([])
    s.toggle(s.rows[1])
    expect(s.selectedIds).toEqual([2])
  })

})
