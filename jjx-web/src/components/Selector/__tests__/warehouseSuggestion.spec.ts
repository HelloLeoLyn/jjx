vi.mock('element-plus/es/components/select/style/css', () => ({}))
vi.mock('element-plus/es/components/option/style/css', () => ({}))
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, shallowMount } from '@vue/test-utils'
import WarehouseSelector from '../WarehouseSelector.vue'
const api = vi.hoisted(() => ({ getAllEnabled: vi.fn() }))
vi.mock('@/api/inventory/warehouse', () => ({ warehouseApi: api }))
const warehouse = (warehouseCode: string, warehouseId: number, status = '1') => ({ warehouseCode, warehouseId, status })
beforeEach(() => vi.resetAllMocks())
describe('公共仓库选择器默认建议', () => {
  it('异步加载启用仓库后仅按编码发建议，不主动覆盖调用方选值', async () => {
    let resolve!: (value: any) => void
    api.getAllEnabled.mockImplementation(() => new Promise(r => { resolve = r }))
    const wrapper = shallowMount(WarehouseSelector, { props: { modelValue: 999, suggestedCode: 'WH-RAW' } })
    resolve({ data: [warehouse('WH-INK', 50), warehouse('WH-RAW', 82)] })
    await flushPromises()
    expect(wrapper.emitted('suggest')?.at(-1)?.[0]).toEqual(warehouse('WH-RAW', 82))
    expect(wrapper.emitted('update:modelValue')).toBeUndefined()
    wrapper.unmount()
  })
  it('停用、缺失及重复编码均不给错误默认值', async () => {
    api.getAllEnabled.mockResolvedValue({ data: [warehouse('WH-RAW', 2, '0'), warehouse('WH-FG', 3), warehouse('WH-FG', 4)] })
    const wrapper = shallowMount(WarehouseSelector, { props: { suggestedCode: 'WH-RAW' } })
    await flushPromises()
    expect(wrapper.emitted('suggest')?.at(-1)?.[0]).toBeNull()
    await wrapper.setProps({ suggestedCode: 'WH-SEMI' })
    expect(wrapper.emitted('suggest')?.at(-1)?.[0]).toBeNull()
    await wrapper.setProps({ suggestedCode: 'WH-FG' })
    expect(wrapper.emitted('suggest')?.at(-1)?.[0]).toBeNull()
    wrapper.unmount()
  })
  it('建议码改变使用最新品类，取消建议后迟到列表不再发建议', async () => {
    let resolve!: (value: any) => void
    api.getAllEnabled.mockImplementation(() => new Promise(r => { resolve = r }))
    const wrapper = shallowMount(WarehouseSelector, { props: { suggestedCode: 'WH-RAW' } })
    await wrapper.setProps({ suggestedCode: 'WH-INK' })
    resolve({ data: [warehouse('WH-RAW', 2), warehouse('WH-INK', 3)] })
    await flushPromises()
    expect(wrapper.emitted('suggest')?.at(-1)?.[0]).toEqual(warehouse('WH-INK', 3))
    await wrapper.setProps({ suggestedCode: undefined })
    const count = wrapper.emitted('suggest')?.length
    await flushPromises()
    expect(wrapper.emitted('suggest')?.length).toBe(count)
    wrapper.unmount()
  })
})
