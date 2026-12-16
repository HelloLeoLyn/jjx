import { beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent } from 'vue'
import { flushPromises, mount } from '@vue/test-utils'
import FilmLocationPicker from '../FilmLocationPicker.vue'

const mocks = vi.hoisted(() => ({
  filmLocationWarehouse: vi.fn(),
  filmLocationLeaves: vi.fn(),
  filmLocationLeaf: vi.fn(),
}))
vi.mock('@/api/product/film', () => ({ filmModelApi: mocks }))

const LeafStub = defineComponent({
  name: 'LocationLeafSelect',
  props: ['modelValue', 'warehouseId', 'placeholder', 'disabled', 'clearable', 'fetchLeaves', 'loadLocation'],
  emits: ['update:modelValue'],
  template: '<div class="leaf-stub" />',
})
const NumberStub = defineComponent({
  name: 'ElInputNumber',
  props: ['modelValue', 'min', 'max', 'precision', 'controls', 'disabled', 'valueOnClear', 'placeholder'],
  emits: ['update:modelValue'],
  template: '<input class="slot-stub" />',
})

describe('FilmLocationPicker 菲林库位选择', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    mocks.filmLocationWarehouse.mockResolvedValue({ data: 6 })
    mocks.filmLocationLeaves.mockResolvedValue({ data: [] })
    mocks.filmLocationLeaf.mockResolvedValue({ data: { locationId: 121 } })
  })

  it('取 WH-FLM 菲林仓并透传给 LocationLeafSelect；搜索/回显走菲林接口；清空库位同时清空小格号', async () => {
    const wrapper = mount(FilmLocationPicker, {
      props: { modelValue: '121', slotNo: 2 },
      global: { stubs: { LocationLeafSelect: LeafStub, ElInputNumber: NumberStub } },
    })
    await flushPromises()
    expect(mocks.filmLocationWarehouse).toHaveBeenCalled()
    const leaf = wrapper.findComponent(LeafStub)
    expect(leaf.props('warehouseId')).toBe(6)
    expect(wrapper.findComponent(NumberStub).props('min')).toBe(1)
    expect(wrapper.findComponent(NumberStub).props('max')).toBe(99)
    expect(wrapper.findComponent(NumberStub).props('disabled')).toBe(false)

    await leaf.props('fetchLeaves')(6, 'FA', 50)
    expect(mocks.filmLocationLeaves).toHaveBeenCalledWith('FA', 50)
    await leaf.props('loadLocation')(121)
    expect(mocks.filmLocationLeaf).toHaveBeenCalledWith(121)

    await leaf.vm.$emit('update:modelValue', undefined)
    expect(wrapper.emitted('update:modelValue')?.at(-1)).toEqual([undefined])
    expect(wrapper.emitted('update:slotNo')?.at(-1)).toEqual([null])
    wrapper.unmount()
  })

  it('小格号把数字原样回传，清空回传 null', async () => {
    const wrapper = mount(FilmLocationPicker, {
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

  it('未选库位时小格号禁用；取仓库失败时仍不显示其它仓库', async () => {
    mocks.filmLocationWarehouse.mockRejectedValueOnce(new Error('WH-FLM 不存在'))
    const wrapper = mount(FilmLocationPicker, {
      props: { modelValue: '', slotNo: null },
      global: { stubs: { LocationLeafSelect: LeafStub, ElInputNumber: NumberStub } },
    })
    await flushPromises()
    expect(wrapper.findComponent(LeafStub).props('warehouseId')).toBeNull()
    expect(wrapper.findComponent(NumberStub).props('disabled')).toBe(true)
    wrapper.unmount()
  })
})
