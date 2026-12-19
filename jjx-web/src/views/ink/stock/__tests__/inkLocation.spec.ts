import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, nextTick } from 'vue'
import { flushPromises, shallowMount } from '@vue/test-utils'
import Picker from '../components/InkLocationPicker.vue'
import Panel from '../components/InkLocationPanel.vue'
import Stock from '../index.vue'
import StockPanel from '../components/InkStockPanel.vue'
import LocationPage from '../../location/index.vue'
import { LocationStatusEnum } from '@/enums/inventory/LocationEnum'

const mocks = vi.hoisted(() => ({
  list: vi.fn(),
  leaves: vi.fn(),
  leaf: vi.fn(),
  detail: vi.fn(),
  slots: vi.fn(),
  warehouse: vi.fn(),
  treeChildren: vi.fn(),
  registerLeaves: vi.fn(),
  registerLeaf: vi.fn(),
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
const LeafStub = defineComponent({
  name: 'LocationLeafSelect',
  props: ['modelValue', 'warehouseId', 'placeholder', 'disabled', 'clearable', 'fetchLeaves', 'loadLocation', 'limit', 'autoLoad', 'paged'],
  emits: ['update:modelValue', 'change'],
  template: '<div class="leaf-stub" />',
})
const free = {
  locationId: 1,
  code: 'INK-A1',
  name: '第一位',
  area: 'A区',
  capacity: 99,
  status: LocationStatusEnum.NORMAL.value,
  enabled: true,
  free: true,
  occupiedSlots: [],
  freeSlotCount: 99,
  wholeOccupied: false,
  batches: [],
}
const occupied = {
  ...free,
  locationId: 2,
  code: 'INK-A2',
  free: true,
  occupiedSlots: [1],
  freeSlotCount: 98,
  batches: [
    {
      batchId: 7,
      batchNo: 'INK-2612-0007',
      colorNo: 'C1',
      remainingGrams: 12,
      revision: 3,
      slotNo: 1,
    },
  ],
  batchId: 7,
  batchNo: 'INK-2612-0007',
  colorNo: 'C1',
  remainingGrams: 12,
  revision: 3,
  slotNo: 1,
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
        ElSelect: true,
        ElOption: true,
        LocationLeafSelect: LeafStub,
      },
    },
  })
  wrappers.push(w)
  return w
}
const state = (w: ReturnType<typeof shallowMount>) => (w.vm as any).$.setupState
beforeEach(() => {
  vi.resetAllMocks()
  mocks.warehouse.mockResolvedValue({ data: 3 })
  mocks.treeChildren.mockResolvedValue({ data: [] })
  mocks.list.mockResolvedValue({
    data: { records: [free, occupied, disabled], total: 3, freeCount: 2 },
  })
  mocks.detail.mockImplementation((id: number) =>
    Promise.resolve({ data: id === 1 ? free : id === 2 ? occupied : null })
  )
  mocks.slots.mockResolvedValue({
    data: {
      locationId: 1,
      maxSlot: 99,
      wholeOccupied: false,
      occupiedSlots: [1],
      freeSlots: [2, 3],
      freeSlotCount: 97,
    },
  })
  mocks.leaves.mockResolvedValue({
    data: {
      records: [
        { locationId: 1, locationCode: 'INK-A1', locationName: '第一位', status: '0' },
        { locationId: 2, locationCode: 'INK-A2', locationName: '第二位', status: '0' },
      ],
      total: 2,
    },
  })
  mocks.leaf.mockResolvedValue({ data: null })
  mocks.registerLeaves.mockResolvedValue({ data: [] })
  mocks.registerLeaf.mockResolvedValue({ data: null })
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
  it('选择器直接取 WH-INK 启用末级库位首页 10 条，关键字搜索与翻页带 offset 且不依赖已登记油墨位', async () => {
    const w = render(Picker)
    await flushPromises()
    expect(mocks.warehouse).toHaveBeenCalled()
    const leaf = w.findComponent(LeafStub)
    expect(leaf.props('warehouseId')).toBe(3)
    expect(leaf.props('autoLoad')).toBe(true)
    expect(leaf.props('limit')).toBe(10)
    expect(leaf.props('paged')).toBe(true)
    const leafFree = { locationId: 1, locationCode: 'INK-A1', locationName: '第一位', status: '0' }
    const leafSecond = { locationId: 2, locationCode: 'INK-A2', locationName: '第二位', status: '0' }
    mocks.leaves.mockResolvedValueOnce({
      data: { records: [leafFree, leafSecond], total: 23 },
    })
    const home = await state(w).fetchLeaves(3, '', 10, 0)
    expect(mocks.leaves).toHaveBeenCalledWith({ keyword: undefined, limit: 10, offset: 0 })
    expect(home.data).toEqual([leafFree, leafSecond])
    expect(home.total).toBe(23)
    expect(mocks.list).not.toHaveBeenCalled()
    mocks.leaves.mockResolvedValueOnce({
      data: { records: [leafSecond], total: 23 },
    })
    const result = await state(w).fetchLeaves(3, ' A ', 10, 10)
    expect(mocks.leaves).toHaveBeenLastCalledWith({ keyword: 'A', limit: 10, offset: 10 })
    expect(result.data).toEqual([leafSecond])
    leaf.vm.$emit('update:modelValue', '1')
    expect(w.emitted('update:modelValue')).toEqual([['1']])
  })
  it('选定库位后只查该库位空闲序号，占用序号不可选、整格占用提示无空位', async () => {
    const w = render(Picker, { modelValue: 1, slotNo: null })
    await flushPromises()
    expect(mocks.slots).toHaveBeenCalledWith(1, undefined)
    const s = state(w)
    expect(s.freeSlots).toEqual([2, 3])
    s.onSlotChange(1)
    expect(w.emitted('update:slotNo')).toBeUndefined()
    s.onSlotChange(4)
    expect(w.emitted('update:slotNo')).toBeUndefined()
    s.onSlotChange(3)
    expect(w.emitted('update:slotNo')?.at(-1)).toEqual([3])
    mocks.slots.mockResolvedValueOnce({
      data: {
        locationId: 9,
        maxSlot: 99,
        wholeOccupied: true,
        occupiedSlots: [],
        freeSlots: [],
        freeSlotCount: 0,
      },
    })
    await w.setProps({ modelValue: 9 })
    await flushPromises()
    expect(s.wholeOccupied).toBe(true)
    expect(s.freeSlots).toEqual([])
    expect(s.slotHint).toBe('该位置已被整格占用，无空位')
  })
  it('编辑已选批次时按 excludeBatchId 排除自身占用并回显当前序号', async () => {
    const w = render(Picker, { modelValue: 1, slotNo: 2, excludeBatchId: 7 })
    await flushPromises()
    expect(mocks.slots).toHaveBeenCalledWith(1, 7)
    expect(state(w).slotKey).toBe(2)
  })
  it('编辑态回显当前 location_id 走 WH-INK 库位接口且不再加载可选项', async () => {
    mocks.leaf.mockResolvedValueOnce({
      data: { locationId: 1, locationCode: 'INK-A1', locationName: '第一位', status: '0' },
    })
    const w = render(Picker, { modelValue: 2, disabled: true })
    await flushPromises()
    const leaf = w.findComponent(LeafStub)
    expect(leaf.props('warehouseId')).toBeNull()
    const loaded = await state(w).loadLocation(1)
    expect(mocks.leaf).toHaveBeenCalledWith(1)
    expect(mocks.detail).not.toHaveBeenCalled()
    expect(loaded.data).toMatchObject({ locationId: 1, locationCode: 'INK-A1' })
    leaf.vm.$emit('update:modelValue', '3')
    expect(w.emitted('update:modelValue')).toBeUndefined()
  })
  it('WH-INK 无启用末级库位时候选为空且已选值保持', async () => {
    const w = render(Picker, { modelValue: 5 })
    await flushPromises()
    mocks.leaves.mockResolvedValueOnce({ data: { records: [], total: 0 } })
    const home = await state(w).fetchLeaves(3, '', 10, 0)
    expect(home.data).toEqual([])
    expect(home.total).toBe(0)
    expect(w.props('modelValue')).toBe(5)
  })
  it('油墨库位登记只选 WH-INK 末级库位，保存只提交 locationId 与区域', async () => {
    const w = render(Panel)
    await flushPromises()
    const s = state(w)
    s.edit()
    await flushPromises()
    expect(s.editing).toBe(true)
    expect(mocks.warehouse).toHaveBeenCalled()
    const leaf = w.findComponent(LeafStub)
    expect(leaf.exists()).toBe(true)
    leaf.vm.$emit('update:modelValue', '1')
    leaf.vm.$emit('change', {
      locationId: 1,
      locationCode: 'KA-R01L01B01',
      locationName: 'A区-01架-01层-01格',
    })
    await nextTick()
    expect(s.form.area).toBe('A区')
    await s.save()
    expect(mocks.create).toHaveBeenCalledWith({ locationId: 1, area: 'A区' })
    expect(mocks.create.mock.calls[0][0]).not.toHaveProperty('code')
    expect(mocks.create.mock.calls[0][0]).not.toHaveProperty('name')
  })
  it('编辑已有油墨位只改区域，编码名称跟随库位主数据', async () => {
    const w = render(Panel)
    await flushPromises()
    const s = state(w)
    s.edit(free)
    expect(s.form.code).toBe('INK-A1')
    expect(s.form.name).toBe('第一位')
    s.form.area = ' B区 '
    await s.save()
    expect(mocks.update).toHaveBeenCalledWith('INK-A1', { area: 'B区' })
    expect(mocks.create).not.toHaveBeenCalled()
  })
  it('库存页不再包裹库存页签，独立油墨库位页改为树表格懒加载', async () => {
    const stock = render(Stock)
    expect(stock.findComponent(Panel).exists()).toBe(false)
    expect(stock.findComponent(StockPanel).exists()).toBe(true)
    expect(stock.findAllComponents({ name: 'ElTabPane' })).toHaveLength(0)
    expect(stock.findAllComponents({ name: 'ElTabs' })).toHaveLength(0)
    const page = render(LocationPage)
    await flushPromises()
    expect(page.findComponent(Panel).exists()).toBe(false)
    expect(mocks.treeChildren).toHaveBeenCalledWith(3, null)
  })
  it('位置页显示占用、空位计数并可筛选空位', async () => {
    const w = render(Panel)
    await flushPromises()
    const s = state(w)
    expect(s.freeCount).toBe(2)
    expect(s.rows[1]).toMatchObject({
      batchId: 7,
      colorNo: 'C1',
      remainingGrams: 12,
      occupiedSlots: [1],
      freeSlotCount: 98,
    })
    s.onlyFree = true
    expect(s.displayRows).toEqual([free, occupied])
    await s.fetchCandidates(3, 'A', 20)
    expect(mocks.registerLeaves).toHaveBeenCalledWith('A', 20)
  })
  it('移库带目标序号，只传位置/序号/原版本和原因，既不新建批次也不提交重量/色号', async () => {
    const w = render(Panel)
    await flushPromises()
    const s = state(w)
    s.openMove(occupied)
    expect(s.movingBatch).toMatchObject({ fromSlot: 1 })
    await s.move()
    expect(mocks.move).not.toHaveBeenCalled()
    Object.assign(s.moveForm, {
      toLocationId: String(free.locationId),
      toSlotNo: 5,
      reason: '  清理柜位  ',
    })
    await s.move()
    expect(mocks.move).toHaveBeenCalledWith(7, {
      toLocationId: 1,
      toSlotNo: 5,
      expectedRevision: 3,
      reason: '清理柜位',
    })
    expect(mocks.create).not.toHaveBeenCalled()
    expect(mocks.update).not.toHaveBeenCalled()
    expect(s.moving).toBe(false)
  })
  it('位置页显示每格占用序号与空闲数量，占用批次带序号并可移库', async () => {
    const w = render(Panel)
    await flushPromises()
    const s = state(w)
    expect(s.total).toBe(3)
    expect(s.rows[1]).toMatchObject({
      occupiedSlots: [1],
      freeSlotCount: 98,
      wholeOccupied: false,
      slotNo: 1,
    })
    expect(s.slotOccupancy(s.rows[1])).toBe('1')
    expect(s.batchesOf(s.rows[1])[0]).toMatchObject({ batchId: 7, slotNo: 1 })
    expect(s.slotText(1)).toBe('1')
    expect(s.slotText(null)).toBe('整格')
    expect(s.locationSlotLabel('INK-A2', 1)).toBe('INK-A2-1')
  })
  it('旧文本归类使用原批次与版本，移库失败保留表单，空位历史可查', async () => {
    const w = render(Panel)
    await flushPromises()
    const s = state(w)
    s.openLegacy({ batchId: 9, batchNo: 'OLD', legacyText: '柜第二层', revision: 5 })
    s.moveForm.toLocationId = String(free.locationId)
    mocks.move.mockRejectedValueOnce(new Error('位置被占用'))
    await s.move()
    expect(s.moving).toBe(true)
    expect(mocks.move).toHaveBeenCalledWith(9, {
      toLocationId: 1,
      toSlotNo: null,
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
