import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent } from 'vue'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import Picker from '../components/InkLocationPicker.vue'
import LeafSelect from '@/components/inventory/LocationLeafSelect.vue'
import type { InkLocation } from '@/api/engineering/inkLocation'

const mocks = vi.hoisted(() => ({
  list: vi.fn(),
  detail: vi.fn(),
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

function inkOf(id: number): InkLocation {
  return {
    locationId: id,
    code: `INK-${id}`,
    name: `位置${id}`,
    area: 'A区',
    capacity: 99,
    status: '0',
    enabled: true,
    free: true,
    occupiedSlots: [],
    freeSlotCount: 99,
    wholeOccupied: false,
    batches: [],
  }
}
const allInk = Array.from({ length: 25 }, (_, index) => inkOf(index + 1))

function listPage(params: { keyword?: string; offset?: number; limit?: number }) {
  const keyword = (params.keyword || '').trim()
  const rows = keyword
    ? allInk.filter((item) => item.code.includes(keyword) || item.name.includes(keyword))
    : allInk
  const offset = Number(params.offset) || 0
  const limit = Number(params.limit) || 10
  return {
    data: {
      records: rows.slice(offset, offset + limit),
      total: rows.length,
      freeCount: rows.length,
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
  mocks.detail.mockResolvedValue({ data: null })
  mocks.list.mockImplementation(async (params: { keyword?: string; offset?: number; limit?: number }) =>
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
    expect(mocks.list).toHaveBeenCalledWith({
      keyword: undefined,
      availableOnly: true,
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
    expect(mocks.list).toHaveBeenLastCalledWith({
      keyword: undefined,
      availableOnly: true,
      limit: 10,
      offset: 10,
    })
    const values = optionValues(wrapper)
    expect(values).toHaveLength(20)
    expect(new Set(values).size).toBe(20)
    expect(wrapper.text()).toContain('还有 5 条')
    await (leaf.vm as any).loadMore()
    await flushPromises()
    expect(mocks.list).toHaveBeenLastCalledWith({
      keyword: undefined,
      availableOnly: true,
      limit: 10,
      offset: 20,
    })
    expect(optionValues(wrapper)).toHaveLength(25)
    expect(wrapper.text()).not.toContain('还有')
    const calls = mocks.list.mock.calls.length
    await (leaf.vm as any).loadMore()
    expect(mocks.list.mock.calls.length).toBe(calls)
  })

  it('关键字防抖远程搜索重置首页，清空关键字回到首页', async () => {
    const wrapper = await mountPicker()
    const leaf = wrapper.findComponent(LeafSelect)
    await (leaf.vm as any).loadMore()
    await flushPromises()
    expect(optionValues(wrapper)).toHaveLength(20)

    await searchKeyword(wrapper, 'INK-1')
    expect(mocks.list).toHaveBeenLastCalledWith({
      keyword: 'INK-1',
      availableOnly: true,
      limit: 10,
      offset: 0,
    })
    expect(optionValues(wrapper)).toEqual(['1', '10', '11', '12', '13', '14', '15', '16', '17', '18'])
    expect(wrapper.text()).toContain('还有 1 条')

    await searchKeyword(wrapper, '')
    expect(mocks.list).toHaveBeenLastCalledWith({
      keyword: undefined,
      availableOnly: true,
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
})
