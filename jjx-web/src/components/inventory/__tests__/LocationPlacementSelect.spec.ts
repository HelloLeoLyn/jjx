import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import Select from '../LocationLeafSelect.vue'
const api = vi.hoisted(() => ({
  placementOptions: vi.fn(),
  searchLeaves: vi.fn(),
  getInfo: vi.fn(),
}))
vi.mock('@/api/inventory/location', () => ({ locationApi: api }))
const stubs = {
  ElSelect: { props: ['modelValue', 'disabled'], template: '<div><slot /></div>' },
  ElOption: {
    props: ['disabled', 'label', 'value'],
    template: '<div :data-disabled="disabled"><slot /></div>',
  },
}
const wrappers: ReturnType<typeof mount>[] = []
const row = (id = 2, extra = {}) => ({
  locationId: id,
  warehouseId: 1,
  locationCode: `RA-${id}`,
  locationName: `A区${id}`,
  occupied: true,
  sameMaterial: true,
  disabled: false,
  reason: '',
  capacityKnown: false,
  capacityText: '容量未设置，需现场确认',
  occupancyText: '胶膜 · 2批',
  rank: 0,
  ...extra,
})
const incoming = [{ key: '1:1', warehouseId: 1, unit: 'M', materialCode: 'M1', quantity: 100 }]
beforeEach(() => {
  vi.clearAllMocks()
  api.placementOptions.mockResolvedValue({ data: { records: [row()], total: 1 } })
  api.getInfo.mockResolvedValue({ data: row() })
})
afterEach(() => wrappers.splice(0).forEach((w) => w.unmount()))
async function render(extra = {}) {
  const wrapper = mount(Select, {
    props: { warehouseId: 1, placement: { incoming, focusKey: '1:1' }, ...extra },
    global: { stubs },
  })
  wrappers.push(wrapper)
  await flushPromises()
  return wrapper
}
describe('公共库位试放选择', () => {
  it('显示物料批次和未知容量提示，默认推荐由后端给出', async () => {
    const wrapper = await render()
    expect(wrapper.text()).toContain('胶膜 · 2批')
    expect(wrapper.text()).toContain('容量未设置，需现场确认')
    expect(api.placementOptions).toHaveBeenCalledWith(
      expect.objectContaining({ warehouseId: 1, incoming, focusKey: '1:1', filter: 'recommended' })
    )
    expect(api.searchLeaves).not.toHaveBeenCalled()
  })
  it('全部筛选展示禁选原因；选中值保留以供修正', async () => {
    api.placementOptions.mockResolvedValue({
      data: { records: [row(2, { disabled: true, reason: '超过位置容量：A区' })], total: 1 },
    })
    const wrapper = await render({ modelValue: '2' })
    await wrapper
      .findAll('button')
      .find((b) => b.text() === '全部')!
      .trigger('click')
    await flushPromises()
    expect(api.placementOptions.mock.calls.at(-1)[0]).toMatchObject({
      filter: 'all',
      includeIds: [2],
    })
    expect(wrapper.text()).toContain('超过位置容量：A区')
    expect(wrapper.find('[data-disabled="true"]').exists()).toBe(true)
    expect(wrapper.emitted('update:modelValue')).toBeUndefined()
  })
  it('搜索分页发送偏移；回显附加项不消耗下一页条数', async () => {
    api.placementOptions
      .mockResolvedValueOnce({ data: { records: [row(1), row(99)], total: 3 } })
      .mockResolvedValueOnce({ data: { records: [row(2), row(99)], total: 3 } })
    const wrapper = await render({ modelValue: '99', limit: 1 })
    await (wrapper.vm as any).loadMore()
    expect(api.placementOptions.mock.calls[1][0].offset).toBe(1)
  })
})
