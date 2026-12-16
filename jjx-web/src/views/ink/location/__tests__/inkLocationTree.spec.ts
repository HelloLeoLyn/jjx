import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { nextTick } from 'vue'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import LocationPage from '../index.vue'
import { LocationStatusEnum } from '@/enums/inventory/LocationEnum'

const mocks = vi.hoisted(() => ({
  list: vi.fn(),
  detail: vi.fn(),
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
}))
vi.mock('@/api/engineering/inkLocation', () => ({ inkLocationApi: mocks }))

const zone = {
  locationId: 100,
  locationCode: 'KA',
  locationName: 'A区',
  warehouseId: 3,
  parentId: null,
  capacity: null,
  usedCapacity: null,
  capacityEnabled: false,
  status: LocationStatusEnum.NORMAL.value,
  leaf: false,
  hasChildren: true,
  path: 'A区',
  balances: [],
  children: [],
}
const shelf = {
  ...zone,
  locationId: 101,
  locationCode: 'KA-R01',
  locationName: 'A区-01架',
  parentId: 100,
  leaf: true,
  hasChildren: false,
  path: 'A区 / A区-01架',
}
const inkRow = {
  locationId: 1,
  code: 'INK-1',
  name: '第一位',
  area: 'A区',
  capacity: 1,
  status: LocationStatusEnum.NORMAL.value,
  enabled: true,
  free: true,
}
const wrappers: VueWrapper[] = []

function renderPage() {
  const wrapper = mount(LocationPage, {
    attachTo: document.body,
    global: {
      plugins: [ElementPlus],
      directives: { hasPermi: () => {} },
      stubs: { AppDialog: true, LocationLeafSelect: true },
    },
  })
  wrappers.push(wrapper)
  return wrapper
}
async function settle() {
  await flushPromises()
  await nextTick()
  await new Promise((resolve) => setTimeout(resolve, 20))
}

beforeEach(() => {
  vi.resetAllMocks()
  mocks.warehouse.mockResolvedValue({ data: 3 })
  mocks.treeChildren.mockResolvedValue({ data: [zone] })
  mocks.list.mockResolvedValue({ data: { records: [inkRow], total: 1, freeCount: 1 } })
  mocks.detail.mockResolvedValue({ data: null })
  mocks.registerLeaves.mockResolvedValue({ data: [] })
  mocks.registerLeaf.mockResolvedValue({ data: null })
  mocks.legacy.mockResolvedValue({ data: [] })
  mocks.history.mockResolvedValue({ data: [] })
  mocks.create.mockResolvedValue({})
  mocks.update.mockResolvedValue({})
  mocks.move.mockResolvedValue({})
  mocks.status.mockResolvedValue({})
})
afterEach(() => {
  wrappers.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
})

describe('油墨库位左侧懒加载树', () => {
  it('首屏只请求区，展开后才按 parentId 请求下一层', async () => {
    mocks.treeChildren
      .mockResolvedValueOnce({ data: [zone] })
      .mockResolvedValueOnce({ data: [shelf] })
    const wrapper = renderPage()
    await settle()
    expect(mocks.treeChildren).toHaveBeenCalledTimes(1)
    expect(mocks.treeChildren).toHaveBeenLastCalledWith(3, null)
    const treeText = () => wrapper.find('.ink-location-tree').text()
    expect(treeText()).toContain('A区')
    expect(treeText()).not.toContain('A区-01架')
    const expand = wrapper.findAll('.el-tree-node__expand-icon').at(0)
    expect(expand).toBeTruthy()
    await expand!.trigger('click')
    await settle()
    expect(mocks.treeChildren).toHaveBeenCalledTimes(2)
    expect(mocks.treeChildren).toHaveBeenLastCalledWith(3, 100)
    expect(treeText()).toContain('A区-01架')
  })

  it('选中节点按 locationId 过滤，点全部回到全部', async () => {
    const wrapper = renderPage()
    await settle()
    expect(mocks.list).toHaveBeenLastCalledWith({ keyword: undefined })
    const node = wrapper
      .findAll('.el-tree-node__content')
      .find((item) => item.text().includes('A区'))
    expect(node).toBeTruthy()
    await node!.trigger('click')
    await settle()
    expect(mocks.list).toHaveBeenLastCalledWith({ keyword: undefined, locationId: 100 })
    const all = wrapper.findAll('button').find((item) => item.text().trim() === '全部')
    expect(all).toBeTruthy()
    await all!.trigger('click')
    await settle()
    expect(mocks.list).toHaveBeenLastCalledWith({ keyword: undefined })
  })
})
