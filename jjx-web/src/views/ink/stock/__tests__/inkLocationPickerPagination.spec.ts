import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent } from 'vue'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import Picker from '../components/InkLocationPicker.vue'
import LeafSelect from '@/components/inventory/LocationLeafSelect.vue'
import type { LocationLeafOption } from '@/types/inventory/location'

const mocks = vi.hoisted(() => ({
  leaves: vi.fn(),
  leaf: vi.fn(),
  slots: vi.fn(),
  warehouse: vi.fn(),
}))
vi.mock('@/api/engineering/inkLocation', () => ({ inkLocationApi: mocks }))

const SelectStub = defineComponent({
  name: 'ElSelect',
  props: ['modelValue', 'placeholder', 'disabled', 'clearable', 'remoteMethod', 'loading'],
  emits: ['update:modelValue'],
  template: '<div class="select-stub"><slot /></div>',
})
const OptionStub = defineComponent({
  name: 'ElOption',
  props: ['label', 'value'],
  template: '<div class="option-stub">{{ label }}</div>',
})
const stubs = { ElSelect: SelectStub, ElOption: OptionStub }

function inkOf(id: number): LocationLeafOption {
  return {
    locationId: id,
    locationCode: `INK-${id}`,
    locationName: `位置${id}`,
    status: '0',
  }
}
const allInk = Array.from({ length: 25 }, (_, index) => inkOf(index + 1))

function listPage(params: { keyword?: string; offset?: number; limit?: number }) {
  const keyword = (params.keyword || '').trim()
  const rows = keyword
    ? allInk.filter(
        (item) => item.locationCode.includes(keyword) || item.locationName.includes(keyword)
      )
    : allInk
  const offset = Number(params.offset) || 0
  const limit = Number(params.limit) || 10
  return {
    data: {
      records: rows.slice(offset, offset + limit),
      total: rows.length,
    },
  }
}

async function mountPicker() {
  const wrapper = mount(Picker, {
    props: { modelValue: '', slotNo: null },
    global: { stubs },
  })
  wrappers.push(wrapper)
  await flushPromises()
  return wrapper
}

function optionValues(wrapper: VueWrapper) {
  return wrapper.findAllComponents(OptionStub).map((option) => String(option.props('value')))
}

async function searchKeyword(wrapper: VueWrapper, keyword: string) {
  const leaf = wrapper.findComponent(LeafSelect)
  const select = leaf.findComponent(SelectStub)
  ;(select.props('remoteMethod') as (value: string) => void)(keyword)
  await new Promise((resolve) => setTimeout(resolve, 350))
  await flushPromises()
}

const wrappers: VueWrapper[] = []
beforeEach(() => {
  vi.clearAllMocks()
  mocks.warehouse.mockResolvedValue({ data: 3 })
  mocks.slots.mockResolvedValue({
    data: {
      locationId: 1,
      maxSlot: 99,
      wholeOccupied: false,
      occupiedSlots: [],
      freeSlots: [2, 3],
      freeSlotCount: 97,
    },
  })
  mocks.leaf.mockResolvedValue({ data: null })
  mocks.leaves.mockImplementation(async (params: { keyword?: string; offset?: number; limit?: number }) =>
    listPage(params)
  )
})
afterEach(() => wrappers.splice(0).forEach((wrapper) => wrapper.unmount()))

describe('InkLocationPicker 油墨位置分页选择器', () => {
  it('打开即取首页 10 条并展示剩余条数', async () => {
    const wrapper = await mountPicker()
    const leaf = wrapper.findComponent(LeafSelect)
    expect(leaf.props('limit')).toBe(10)
    expect(leaf.props('autoLoad')).toBe(true)
    expect(leaf.props('paged')).toBe(true)
    expect(mocks.leaves).toHaveBeenCalledWith({
      keyword: undefined,
      limit: 10,
      offset: 0,
    })
    expect(optionValues(wrapper)).toEqual(allInk.slice(0, 10).map((item) => String(item.locationId)))
    expect(wrapper.text()).toContain('还有 15 条')
  })

  it('加载下一页追加且不重复，展示剩余条数直到加载完', async () => {
    const wrapper = await mountPicker()
    const leaf = wrapper.findComponent(LeafSelect)
    await (leaf.vm as any).loadMore()
    await flushPromises()
    expect(mocks.leaves).toHaveBeenLastCalledWith({
      keyword: undefined,
      limit: 10,
      offset: 10,
    })
    const values = optionValues(wrapper)
    expect(values).toHaveLength(20)
    expect(new Set(values).size).toBe(20)
    expect(wrapper.text()).toContain('还有 5 条')
    await (leaf.vm as any).loadMore()
    await flushPromises()
    expect(mocks.leaves).toHaveBeenLastCalledWith({
      keyword: undefined,
      limit: 10,
      offset: 20,
    })
    expect(optionValues(wrapper)).toHaveLength(25)
    expect(wrapper.text()).not.toContain('还有')
    const calls = mocks.leaves.mock.calls.length
    await (leaf.vm as any).loadMore()
    expect(mocks.leaves.mock.calls.length).toBe(calls)
  })

  it('关键字防抖远程搜索重置首页，清空关键字回到首页', async () => {
    const wrapper = await mountPicker()
    const leaf = wrapper.findComponent(LeafSelect)
    await (leaf.vm as any).loadMore()
    await flushPromises()
    expect(optionValues(wrapper)).toHaveLength(20)

    await searchKeyword(wrapper, 'INK-1')
    expect(mocks.leaves).toHaveBeenLastCalledWith({
      keyword: 'INK-1',
      limit: 10,
      offset: 0,
    })
    expect(optionValues(wrapper)).toEqual(['1', '10', '11', '12', '13', '14', '15', '16', '17', '18'])
    expect(wrapper.text()).toContain('还有 1 条')

    await searchKeyword(wrapper, '')
    expect(mocks.leaves).toHaveBeenLastCalledWith({
      keyword: undefined,
      limit: 10,
      offset: 0,
    })
    expect(optionValues(wrapper)).toHaveLength(10)
    expect(wrapper.text()).toContain('还有 15 条')
  })

  it('选位与小格号仍可用', async () => {
    const wrapper = await mountPicker()
    const leaf = wrapper.findComponent(LeafSelect)
    leaf.findComponent(SelectStub).vm.$emit('update:modelValue', '1')
    expect(wrapper.emitted('update:modelValue')?.at(-1)).toEqual(['1'])
    await wrapper.setProps({ modelValue: '1' })
    await flushPromises()
    expect(mocks.slots).toHaveBeenCalledWith(1, undefined)
    const state = (wrapper.vm as any).$.setupState
    expect(state.freeSlots).toEqual([2, 3])
    state.onSlotChange(1)
    expect(wrapper.emitted('update:slotNo')).toBeUndefined()
    state.onSlotChange(3)
    expect(wrapper.emitted('update:slotNo')?.at(-1)).toEqual([3])
  })

  it('WH-INK 无启用末级库位时候选为空且不显示加载更多', async () => {
    mocks.leaves.mockResolvedValue({ data: { records: [], total: 0 } })
    const wrapper = await mountPicker()
    expect(optionValues(wrapper)).toEqual([])
    expect(wrapper.text()).not.toContain('加载更多')
  })

  it('回显已选库位走只读 leaf 接口，不要求已登记油墨位', async () => {
    mocks.leaf.mockResolvedValueOnce({
      data: { locationId: 7, locationCode: 'INK-7', locationName: '位置7', status: '0' },
    })
    const wrapper = mount(Picker, {
      props: { modelValue: 7, slotNo: null },
      global: { stubs },
    })
    wrappers.push(wrapper)
    await flushPromises()
    expect(mocks.leaf).toHaveBeenCalledWith(7)
    expect(wrapper.text()).toContain('INK-7')
  })
})
