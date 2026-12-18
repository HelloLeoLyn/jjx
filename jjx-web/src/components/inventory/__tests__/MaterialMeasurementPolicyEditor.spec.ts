vi.mock('element-plus/es/components/base/style/css', () => ({}))
vi.mock('element-plus/es/components/row/style/css', () => ({}))
vi.mock('element-plus/es/components/col/style/css', () => ({}))
vi.mock('element-plus/es/components/form-item/style/css', () => ({}))
vi.mock('element-plus/es/components/select/style/css', () => ({}))
vi.mock('element-plus/es/components/option/style/css', () => ({}))
vi.mock('element-plus/es/components/button/style/css', () => ({}))
vi.mock('element-plus/es/components/alert/style/css', () => ({}))
vi.mock('element-plus/es/components/input-number/style/css', () => ({}))
import { describe, expect, it, vi } from 'vitest'
import { shallowMount } from '@vue/test-utils'
import { ElSelect } from 'element-plus'
import Editor from '../MaterialMeasurementPolicyEditor.vue'
import type { MeasurementPolicy } from '@/types/inventory/measurement'
const units = ['PCS', 'SHEET', 'ROLL', 'M', '㎡', 'KG', 'G'].map(code => ({ code, label: code }))
function open(policy: MeasurementPolicy | null, defaultPolicy?: MeasurementPolicy) {
  return shallowMount(Editor, { props: { modelValue: policy, units, defaultUnit: 'PCS', defaultPolicy },
    global: { renderStubDefaultSlot: true } })
}
describe('品类计量默认与实物单位联动', () => {
  it('面积类允许片/卷/米切换，联动公式后仍是面积计价', async () => {
    const wrapper = open({ physicalUnit: 'M', priceUnit: '㎡', mode: 'LENGTH_AREA' })
    const physical = wrapper.findAllComponents(ElSelect)[0]
    for (const [unit, mode] of [['PCS', 'PIECE_AREA'], ['ROLL', 'ROLL_AREA'], ['M', 'LENGTH_AREA']]) {
      physical.vm.$emit('update:modelValue', unit)
      expect(wrapper.emitted('update:modelValue')?.at(-1)?.[0]).toEqual({ physicalUnit: unit, priceUnit: '㎡', mode })
    }
    wrapper.unmount()
  })
  it('没有面积模板时手动启用不把电子元件PCS推成面积', async () => {
    const wrapper = open(null)
    wrapper.findComponent({ name: 'ElButton' }).vm.$emit('click')
    expect(wrapper.emitted('update:modelValue')?.[0]?.[0]).toEqual({ physicalUnit: 'PCS', priceUnit: 'PCS', mode: 'SAME' })
    wrapper.unmount()
  })
  it('有面积模板时手动启用沿用实物单位匹配公式', async () => {
    const wrapper = open(null, { physicalUnit: 'M', priceUnit: '㎡', mode: 'LENGTH_AREA' })
    wrapper.findComponent({ name: 'ElButton' }).vm.$emit('click')
    expect(wrapper.emitted('update:modelValue')?.[0]?.[0]).toEqual({ physicalUnit: 'PCS', priceUnit: '㎡', mode: 'PIECE_AREA' })
    wrapper.unmount()
  })
  it('克→公斤模式只允许实物克与计价公斤，切换时补全KG', () => {
    const wrapper = open({ physicalUnit: 'G', priceUnit: 'G', mode: 'SAME' })
    const mode = wrapper.findAllComponents(ElSelect)[2]
    mode.vm.$emit('update:modelValue', 'GRAM_KILOGRAM')
    expect(wrapper.emitted('update:modelValue')?.at(-1)?.[0]).toEqual({ physicalUnit: 'G', priceUnit: 'KG', mode: 'GRAM_KILOGRAM' })
    wrapper.unmount()
  })
  it('打开已有重量策略不主动改写', () => {
    const wrapper = open({ physicalUnit: 'PCS', priceUnit: 'KG', mode: 'PIECE_WEIGHT', unitWeightG: 10 })
    expect(wrapper.emitted('update:modelValue')).toBeUndefined()
    wrapper.unmount()
  })
  it('油墨计价可在G/KG切换，库存单位保持G且自动选择既有固定换算', () => {
    const wrapper = shallowMount(Editor, { props: { modelValue: { physicalUnit: 'G', priceUnit: 'G', mode: 'SAME' }, units, gramPricing: true }, global: { renderStubDefaultSlot: true } })
    const [physical, price] = wrapper.findAllComponents(ElSelect)
    expect(physical.props('disabled')).toBe(true)
    price.vm.$emit('update:modelValue', 'KG')
    expect(wrapper.emitted('update:modelValue')?.at(-1)?.[0]).toEqual({ physicalUnit: 'G', priceUnit: 'KG', mode: 'GRAM_KILOGRAM' })
    price.vm.$emit('update:modelValue', 'G')
    expect(wrapper.emitted('update:modelValue')?.at(-1)?.[0]).toEqual({ physicalUnit: 'G', priceUnit: 'G', mode: 'SAME' })
    wrapper.unmount()
  })

})
