import { flushPromises, mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import { describe, expect, it, vi } from 'vitest'
import ColorCodePicker from '../ColorCodePicker.vue'
import { colorSampleApi } from '@/api/engineering/colorSample'

vi.mock('@/api/engineering/colorSample', () => ({
  colorSampleApi: { list: vi.fn() },
}))

describe('色号选择器：色号带出屏幕色值', () => {
  it('选中已建档色号时抛 pick 并带 hex；手输未建档色号只回填文本', async () => {
    const sample = { code: 'PANTONE 186C', label: 'PANTONE 186C', group: '红/粉', hex: '#C8102E' }
    vi.mocked(colorSampleApi.list).mockResolvedValue({ data: [sample] } as never)

    const wrapper = mount(ColorCodePicker, {
      props: { modelValue: '' },
      global: { plugins: [ElementPlus] },
    })
    await flushPromises()

    const select = wrapper.findComponent({ name: 'ElSelect' })
    select.vm.$emit('update:modelValue', 'PANTONE 186C')
    await flushPromises()

    expect(wrapper.emitted('update:modelValue')!.at(-1)).toEqual(['PANTONE 186C'])
    expect(wrapper.emitted('pick')!.at(-1)).toEqual([sample])

    select.vm.$emit('update:modelValue', 'RAL 9011')
    await flushPromises()

    expect(wrapper.emitted('update:modelValue')!.at(-1)).toEqual(['RAL 9011'])
    expect(wrapper.emitted('pick')!.length).toBe(1)
  })

  it('色卡接口不可用时不阻塞手输色号', async () => {
    vi.mocked(colorSampleApi.list).mockRejectedValue(new Error('offline'))

    const wrapper = mount(ColorCodePicker, {
      props: { modelValue: '' },
      global: { plugins: [ElementPlus] },
    })
    await flushPromises()

    wrapper.findComponent({ name: 'ElSelect' }).vm.$emit('update:modelValue', 'PANTONE 300C')
    await flushPromises()

    expect(wrapper.emitted('update:modelValue')!.at(-1)).toEqual(['PANTONE 300C'])
    expect(wrapper.emitted('pick')).toBeUndefined()
  })
})
