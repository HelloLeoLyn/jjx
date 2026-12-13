import { flushPromises, mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import { describe, expect, it, vi } from 'vitest'
import ColorCodePicker from '../ColorCodePicker.vue'
import { colorSampleApi } from '@/api/engineering/colorSample'

vi.mock('@/api/engineering/colorSample', () => ({
  colorSampleApi: { list: vi.fn() },
}))

describe('色号选择器：色号带出屏幕色值', () => {
  it('已建档色号抛 pick 并带 hex；未建档文本不回填', async () => {
    const sample = { code: 'PANTONE 186C', label: 'PANTONE 186C', group: '红/粉', hex: '#C8102E' }
    vi.mocked(colorSampleApi.list).mockResolvedValue({ data: [sample] } as never)

    const wrapper = mount(ColorCodePicker, {
      props: { modelValue: '' },
      global: { plugins: [ElementPlus] },
    })
    await flushPromises()

    const select = wrapper.findComponent({ name: 'ElSelect' })
    expect(select.props('allowCreate')).toBe(false)
    select.vm.$emit('update:modelValue', 'PANTONE 186C')
    await flushPromises()

    expect(wrapper.emitted('update:modelValue')!.at(-1)).toEqual(['PANTONE 186C'])
    expect(wrapper.emitted('pick')!.at(-1)).toEqual([sample])

    select.vm.$emit('update:modelValue', 'RAL 9011')
    await flushPromises()

    expect(wrapper.emitted('update:modelValue')!.at(-1)).toEqual(['PANTONE 186C'])
    expect(wrapper.emitted('pick')!.length).toBe(1)
  })

  it('接口不可用时不放行任意文本', async () => {
    vi.mocked(colorSampleApi.list).mockRejectedValue(new Error('offline'))

    const wrapper = mount(ColorCodePicker, {
      props: { modelValue: '' },
      global: { plugins: [ElementPlus] },
    })
    await flushPromises()

    wrapper.findComponent({ name: 'ElSelect' }).vm.$emit('update:modelValue', 'PANTONE 300C')
    await flushPromises()

    expect(wrapper.emitted('update:modelValue')).toBeUndefined()
    expect(wrapper.emitted('pick')).toBeUndefined()
  })
})
