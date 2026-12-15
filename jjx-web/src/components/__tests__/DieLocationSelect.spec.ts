import { beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent } from 'vue'
import { flushPromises, mount } from '@vue/test-utils'
import DieLocationSelect from '../DieLocationSelect.vue'

const mocks = vi.hoisted(() => ({ dieLocationWarehouse: vi.fn() }))
vi.mock('@/api/engineering/resource', () => ({ engineeringResourceApi: mocks }))

const LeafStub = defineComponent({
  name: 'LocationLeafSelect',
  props: ['modelValue', 'warehouseId', 'placeholder', 'disabled', 'clearable'],
  emits: ['update:modelValue'],
  template: '<div class="leaf-stub" />',
})
const NumberStub = defineComponent({
  name: 'ElInputNumber',
  props: ['modelValue', 'min', 'max', 'precision', 'controls', 'disabled', 'valueOnClear', 'placeholder'],
  emits: ['update:modelValue'],
  template: '<input class="slot-stub" />',
})

describe('DieLocationSelect 刀模库位选择', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    mocks.dieLocationWarehouse.mockResolvedValue({ data: 5 })
  })

  it('取 WH-DIE 刀模仓并透传给 LocationLeafSelect；清空库位同时清空小格号', async () => {
    const wrapper = mount(DieLocationSelect, {
      props: { modelValue: '121', slotNo: 2 },
      global: { stubs: { LocationLeafSelect: LeafStub, ElInputNumber: NumberStub } },
    })
    await flushPromises()
    expect(mocks.dieLocationWarehouse).toHaveBeenCalled()
    const leaf = wrapper.findComponent(LeafStub)
    expect(leaf.props('warehouseId')).toBe(5)
    expect(wrapper.findComponent(NumberStub).props('min')).toBe(1)
    expect(wrapper.findComponent(NumberStub).props('max')).toBe(99)

    await leaf.vm.$emit('update:modelValue', undefined)
    expect(wrapper.emitted('update:modelValue')?.at(-1)).toEqual([undefined])
    expect(wrapper.emitted('update:slotNo')?.at(-1)).toEqual([null])
    wrapper.unmount()
  })

  it('小格号把数字原样回传，清空回传 null', async () => {
    const wrapper = mount(DieLocationSelect, {
      props: { modelValue: '121', slotNo: 2 },
      global: { stubs: { LocationLeafSelect: LeafStub, ElInputNumber: NumberStub } },
    })
    await flushPromises()
    const slot = wrapper.findComponent(NumberStub)
    await slot.vm.$emit('update:modelValue', 99)
    expect(wrapper.emitted('update:slotNo')?.at(-1)).toEqual([99])
    await slot.vm.$emit('update:modelValue', null)
    expect(wrapper.emitted('update:slotNo')?.at(-1)).toEqual([null])
    wrapper.unmount()
  })
})
