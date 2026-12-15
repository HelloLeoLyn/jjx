import { beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent } from 'vue'
import { flushPromises, mount } from '@vue/test-utils'
import LocationLeafSelect from '../LocationLeafSelect.vue'

const mocks = vi.hoisted(() => ({ searchLeaves: vi.fn(), getInfo: vi.fn() }))
vi.mock('@/api/inventory/location', () => ({ locationApi: mocks }))

const SelectStub = defineComponent({
  name: 'ElSelect',
  props: ['modelValue', 'placeholder', 'disabled', 'clearable', 'remoteMethod', 'loading'],
  emits: ['update:modelValue'],
  template: '<div class="location-select-stub"><slot /></div>',
})
const OptionStub = defineComponent({
  name: 'ElOption',
  props: ['label', 'value'],
  template: '<div class="location-option-stub">{{ label }}</div>',
})
const stubs = { ElSelect: SelectStub, ElOption: OptionStub }

function mountSelect(props: Record<string, unknown> = {}) {
  return mount(LocationLeafSelect, { props: { warehouseId: 5, modelValue: '', ...props }, global: { stubs } })
}

describe('LocationLeafSelect 末级库位远程搜索', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    mocks.searchLeaves.mockResolvedValue({ data: [] })
    mocks.getInfo.mockResolvedValue({ data: null })
  })

  it('默认按仓库取前 50 条，输入关键词和 limit 原样传给接口', async () => {
    const wrapper = mountSelect()
    await flushPromises()
    expect(mocks.searchLeaves).toHaveBeenCalledWith(5, '', 50)
    const vm = wrapper.vm as any
    await vm.search('DA-R01')
    expect(mocks.searchLeaves).toHaveBeenLastCalledWith(5, 'DA-R01', 50)
    await wrapper.setProps({ limit: 20 })
    await vm.search('02格')
    expect(mocks.searchLeaves).toHaveBeenLastCalledWith(5, '02格', 20)
    wrapper.unmount()
  })

  it('选中项回传字符串库位 ID，并回显不在搜索结果中的已选库位', async () => {
    mocks.searchLeaves.mockResolvedValue({ data: [] })
    mocks.getInfo.mockResolvedValue({ data: { locationId: 118, locationCode: 'DA', locationName: 'A区', status: '0' } })
    const wrapper = mountSelect({ modelValue: 118 })
    await flushPromises()
    expect(mocks.getInfo).toHaveBeenCalledWith(118)
    expect(wrapper.findComponent(OptionStub).props('label')).toBe('DA · A区')
    await wrapper.findComponent(SelectStub).vm.$emit('update:modelValue', '118')
    expect(wrapper.emitted('update:modelValue')?.at(-1)).toEqual(['118'])
    wrapper.unmount()
  })

  it('未选仓库时不发起库位搜索', async () => {
    const wrapper = mountSelect({ warehouseId: '' })
    await flushPromises()
    expect(mocks.searchLeaves).not.toHaveBeenCalled()
    expect(wrapper.findComponent(SelectStub).props('disabled')).toBe(true)
    wrapper.unmount()
  })
})