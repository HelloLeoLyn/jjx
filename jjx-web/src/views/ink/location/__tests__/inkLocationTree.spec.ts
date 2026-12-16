import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, nextTick } from 'vue'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import LocationPage from '../index.vue'
import { LocationStatusEnum } from '@/enums/inventory/LocationEnum'

const mocks = vi.hoisted(() => ({
  list: vi.fn(),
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
  success: vi.fn(),
  warning: vi.fn(),
  error: vi.fn(),
}))
vi.mock('@/api/engineering/inkLocation', () => ({ inkLocationApi: mocks }))
vi.mock('element-plus', async (original) => ({
  ...(await original<typeof import('element-plus')>()),
  ElMessage: { success: mocks.success, warning: mocks.warning, error: mocks.error },
  ElMessageBox: { confirm: mocks.confirm },
}))

const LeafStub = defineComponent({
  name: 'LocationLeafSelect',
  props: [
    'modelValue',
    'warehouseId',
    'placeholder',
    'disabled',
    'clearable',
    'fetchLeaves',
    'loadLocation',
    'limit',
    'autoLoad',
  ],
  emits: ['update:modelValue', 'change'],
  template: '<div class="leaf-stub" />',
})
const PickerStub = defineComponent({
  name: 'InkLocationPicker',
  props: ['modelValue', 'slotNo', 'disabled', 'clearable', 'placeholder'],
  emits: ['update:modelValue', 'update:slotNo'],
  template: '<div class="picker-stub" />',
})
const DialogStub = defineComponent({
  name: 'AppDialog',
  props: ['modelValue', 'title'],
  template:
    '<section v-if="modelValue" class="dialog-stub"><h3>{{ title }}</h3><slot /><slot name="footer" /></section>',
})

const base = {
  warehouseId: 3,
  parentId: null,
  capacity: null,
  usedCapacity: null,
  capacityEnabled: false,
  status: LocationStatusEnum.NORMAL.value,
  balances: [],
  children: [],
  leaf: false,
  hasChildren: true,
}
const zone = {
  ...base,
  locationId: 100,
  locationCode: 'KA',
  locationName: 'A区',
  path: 'A区',
}
const shelf = {
  ...base,
  locationId: 101,
  locationCode: 'KA-R01',
  locationName: 'A区-01架',
  parentId: 100,
  path: 'A区 / A区-01架',
}
const leafFree = {
  ...base,
  locationId: 102,
  locationCode: 'KA-R01-L01-B01',
  locationName: 'A区-01架-01层-01格',
  parentId: 101,
  path: 'A区 / A区-01架 / A区-01架-01层 / A区-01架-01层-01格',
  leaf: true,
  hasChildren: false,
}
const leafOccupied = {
  ...leafFree,
  locationId: 103,
  locationCode: 'KA-R01-L01-B02',
  locationName: 'A区-01架-01层-02格',
  path: 'A区 / A区-01架 / A区-01架-01层 / A区-01架-01层-02格',
}
const leafUnregistered = {
  ...leafFree,
  locationId: 104,
  locationCode: 'KA-R01-L01-B03',
  locationName: 'A区-01架-01层-03格',
  path: 'A区 / A区-01架 / A区-01架-01层 / A区-01架-01层-03格',
}
const inkFree = {
  locationId: 102,
  code: leafFree.locationCode,
  name: leafFree.locationName,
  area: 'A区',
  capacity: 1,
  status: LocationStatusEnum.NORMAL.value,
  enabled: true,
  free: true,
}
const inkOccupied = {
  ...inkFree,
  locationId: 103,
  code: leafOccupied.locationCode,
  name: leafOccupied.locationName,
  free: false,
  batchId: 7,
  batchNo: 'INK-2612-0007',
  colorNo: 'C1',
  remainingGrams: 12,
  revision: 3,
  slotNo: 2,
}

const wrappers: VueWrapper[] = []

function renderPage() {
  const wrapper = mount(LocationPage, {
    attachTo: document.body,
    global: {
      plugins: [ElementPlus],
      directives: { hasPermi: () => {} },
      stubs: { AppDialog: DialogStub, LocationLeafSelect: LeafStub, InkLocationPicker: PickerStub },
    },
  })
  wrappers.push(wrapper)
  return wrapper
}
const state = (wrapper: VueWrapper) => wrapper.vm as any
async function settle() {
  await flushPromises()
  await nextTick()
  await new Promise((resolve) => setTimeout(resolve, 20))
}
async function expandRow(wrapper: VueWrapper, index: number) {
  const row = wrapper.findAll('.el-table__row')[index]
  expect(row).toBeTruthy()
  const icon = row.find('.el-table__expand-icon')
  expect(icon.exists()).toBe(true)
  await icon.trigger('click')
  await settle()
}

beforeEach(() => {
  vi.clearAllMocks()
  mocks.warehouse.mockResolvedValue({ data: 3 })
  mocks.treeChildren.mockImplementation((_warehouseId: number, parentId?: number | null) => {
    if (parentId == null) return Promise.resolve({ data: [zone] })
    if (parentId === 100) return Promise.resolve({ data: [shelf] })
    if (parentId === 101)
      return Promise.resolve({ data: [leafFree, leafOccupied, leafUnregistered] })
    return Promise.resolve({ data: [] })
  })
  mocks.list.mockResolvedValue({
    data: { records: [inkFree, inkOccupied], total: 2, freeCount: 1 },
  })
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
afterEach(() => {
  wrappers.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
})

describe('油墨库位树表格（dev-20261216-004）', () => {
  it('首屏只取区，展开后按 parentId 取下一层', async () => {
    const wrapper = renderPage()
    await settle()
    expect(mocks.warehouse).toHaveBeenCalled()
    expect(mocks.treeChildren).toHaveBeenCalledTimes(1)
    expect(mocks.treeChildren).toHaveBeenLastCalledWith(3, null)
    const table = wrapper.findComponent({ name: 'ElTable' })
    expect(table.props('lazy')).toBe(true)
    expect(table.props('defaultExpandAll')).toBeFalsy()
    expect(wrapper.text()).toContain('A区')
    expect(wrapper.text()).not.toContain('A区-01架')
    await expandRow(wrapper, 0)
    expect(mocks.treeChildren).toHaveBeenCalledTimes(2)
    expect(mocks.treeChildren).toHaveBeenLastCalledWith(3, 100)
    expect(wrapper.text()).toContain('A区-01架')
    expect(wrapper.text()).not.toContain('A区-01架-01层-01格')
  })

  it('叶子行显示当前占用（批次/色号/剩余）或空位，未登记末级不冒充空位', async () => {
    const wrapper = renderPage()
    await settle()
    await expandRow(wrapper, 0)
    await expandRow(wrapper, 1)
    const text = wrapper.text()
    expect(text).toContain('INK-2612-0007')
    expect(text).toContain('C1')
    expect(text).toContain('小格号 2')
    expect(text).toContain('剩余 12 g')
    expect(text).toContain('空位')
    expect(text).toContain('未登记')
    const rows = wrapper.findAll('.el-table__row')
    const occupiedRow = rows.find((row) => row.text().includes('INK-2612-0007'))
    const freeRow = rows.find(
      (row) => row.text().includes('空位') && !row.text().includes('INK-2612-0007')
    )
    expect(occupiedRow).toBeTruthy()
    expect(freeRow).toBeTruthy()
    expect(occupiedRow!.findAll('button').some((btn) => btn.text().trim() === '移库')).toBe(true)
    expect(freeRow!.findAll('button').some((btn) => btn.text().trim() === '移库')).toBe(false)
  })

  it('可从节点查看子树，查看全部回到全部并重新取区', async () => {
    const wrapper = renderPage()
    await settle()
    expect(mocks.list).toHaveBeenCalledWith({})
    const zoneRow = wrapper.findAll('.el-table__row')[0]
    const nameBtn = zoneRow.findAll('button').find((btn) => btn.text().trim() === 'A区')
    expect(nameBtn).toBeTruthy()
    await nameBtn!.trigger('click')
    await settle()
    expect(mocks.list).toHaveBeenLastCalledWith({ locationId: 100 })
    expect(wrapper.findAll('.el-table__row')).toHaveLength(1)
    const allBtn = wrapper.findAll('button').find((btn) => btn.text().trim() === '查看全部')
    expect(allBtn).toBeTruthy()
    await allBtn!.trigger('click')
    await settle()
    expect(mocks.list).toHaveBeenLastCalledWith({})
    expect(mocks.treeChildren).toHaveBeenLastCalledWith(3, null)
  })

  it('行内移库弹窗选择目标空位，按 location_id 提交并刷新', async () => {
    const wrapper = renderPage()
    await settle()
    await expandRow(wrapper, 0)
    await expandRow(wrapper, 1)
    const occupiedRow = wrapper
      .findAll('.el-table__row')
      .find((row) => row.text().includes('INK-2612-0007'))!
    const moveBtn = occupiedRow.findAll('button').find((btn) => btn.text().trim() === '移库')!
    await moveBtn.trigger('click')
    await settle()
    expect(wrapper.text()).toContain('目标空位')
    expect(wrapper.findComponent(PickerStub).exists()).toBe(true)
    const listCalls = mocks.list.mock.calls.length
    const vm = state(wrapper)
    vm.moveForm.toLocationId = '102'
    vm.moveForm.toSlotNo = 5
    vm.moveForm.reason = ' 清理柜位 '
    await vm.move()
    await settle()
    expect(mocks.move).toHaveBeenCalledWith(7, {
      toLocationId: 102,
      toSlotNo: 5,
      expectedRevision: 3,
      reason: '清理柜位',
    })
    expect(mocks.create).not.toHaveBeenCalled()
    expect(mocks.update).not.toHaveBeenCalled()
    expect(mocks.list.mock.calls.length).toBeGreaterThan(listCalls)
    expect(vm.moving).toBe(false)
  })

  it('新增油墨位从候选末级库位登记并刷新', async () => {
    const wrapper = renderPage()
    await settle()
    const addBtn = wrapper.findAll('button').find((btn) => btn.text().trim() === '新增油墨位')!
    await addBtn.trigger('click')
    await settle()
    const vm = state(wrapper)
    expect(vm.editing).toBe(true)
    expect(wrapper.findComponent(LeafStub).exists()).toBe(true)
    vm.form.locationId = '105'
    vm.onLocationChange({
      locationId: 105,
      locationCode: 'KA-R01-L01-B04',
      locationName: 'A区-01架-01层-04格',
    })
    expect(vm.form.area).toBe('A区')
    vm.form.area = ' B区 '
    const listCalls = mocks.list.mock.calls.length
    await vm.save()
    await settle()
    expect(mocks.create).toHaveBeenCalledWith({ locationId: 105, area: 'B区' })
    expect(mocks.update).not.toHaveBeenCalled()
    expect(mocks.list.mock.calls.length).toBeGreaterThan(listCalls)
    expect(vm.editing).toBe(false)
  })

  it('编辑已有油墨位只提交区域', async () => {
    const wrapper = renderPage()
    await settle()
    await expandRow(wrapper, 0)
    await expandRow(wrapper, 1)
    const occupiedRow = wrapper
      .findAll('.el-table__row')
      .find((row) => row.text().includes('INK-2612-0007'))!
    const editBtn = occupiedRow.findAll('button').find((btn) => btn.text().trim() === '编辑')!
    await editBtn.trigger('click')
    await settle()
    const vm = state(wrapper)
    expect(vm.editingCode).toBe(inkOccupied.code)
    expect(vm.form.name).toBe(inkOccupied.name)
    vm.form.area = ' C区 '
    await vm.save()
    await settle()
    expect(mocks.update).toHaveBeenCalledWith(inkOccupied.code, { area: 'C区' })
    expect(mocks.create).not.toHaveBeenCalled()
  })

  it('停用/启用经确认提交，占用位置停用按钮禁用', async () => {
    const wrapper = renderPage()
    await settle()
    await expandRow(wrapper, 0)
    await expandRow(wrapper, 1)
    const rows = wrapper.findAll('.el-table__row')
    const freeRow = rows.find(
      (row) => row.text().includes('空位') && !row.text().includes('INK-2612-0007')
    )!
    const stopBtn = freeRow.findAll('button').find((btn) => btn.text().trim() === '停用')!
    expect(stopBtn.attributes('disabled')).toBeUndefined()
    await stopBtn.trigger('click')
    await settle()
    expect(mocks.confirm).toHaveBeenCalled()
    expect(mocks.status).toHaveBeenCalledWith(inkFree.code, false)
    const occupiedRow = rows.find((row) => row.text().includes('INK-2612-0007'))!
    const occupiedStop = occupiedRow
      .findAll('button')
      .find((btn) => btn.text().trim() === '停用')!
    expect(occupiedStop.attributes('disabled')).toBeDefined()
  })

  it('页面不展示历史与旧文本归类，也不调用相关接口', async () => {
    const wrapper = renderPage()
    await settle()
    await expandRow(wrapper, 0)
    await expandRow(wrapper, 1)
    expect(wrapper.text()).not.toContain('历史')
    expect(wrapper.text()).not.toContain('旧文本归类')
    expect(wrapper.text()).not.toContain('历史位置')
    expect(mocks.history).not.toHaveBeenCalled()
    expect(mocks.legacy).not.toHaveBeenCalled()
  })
})