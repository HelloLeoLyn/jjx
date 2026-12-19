import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { defineComponent, reactive } from 'vue'
import { useInboundPlacement } from '../components/useInboundPlacement'
const api = vi.hoisted(() => ({ inboundPlacementPreview: vi.fn() }))
vi.mock('@/api/inventory/location', () => ({ locationApi: api }))
const wrappers: ReturnType<typeof mount>[] = []
const valid = (locationId = 2) => ({
  data: {
    incoming: [{ key: '1:3', warehouseId: 1, quantity: 100, unit: 'M', locationId }],
    measurements: [{ key: '1:3', measured: 100, allowed: 100, unit: 'M', area: 31, problem: '' }],
    placement: {
      valid: true,
      rows: [
        {
          key: '1:3',
          locationId,
          valid: true,
          capacityKnown: false,
          message: '容量未设置，需现场确认',
        },
      ],
    },
  },
})
beforeEach(() => {
  vi.clearAllMocks()
  api.inboundPlacementPreview.mockResolvedValue(valid())
})
afterEach(() => {
  wrappers.splice(0).forEach((w) => w.unmount())
  vi.useRealTimers()
})
function render() {
  const selection = reactive([{ inboundId: 1, items: [{ itemId: 3, locationId: 2 }] }])
  let state!: ReturnType<typeof useInboundPlacement>
  const wrapper = mount(
    defineComponent({
      setup() {
        state = useInboundPlacement(() => selection)
        return {}
      },
      template: '<div />',
    })
  )
  wrappers.push(wrapper)
  return { selection, state }
}
describe('入库预检数量真源与失败保留', () => {
  it('后端返回的实际入库量/单位用于试放；改选不会改收货事实', async () => {
    const { selection, state } = render()
    await state.refresh()
    expect(state.valid.value).toBe(true)
    expect(state.context('1:3').incoming[0]).toMatchObject({
      quantity: 100,
      unit: 'M',
      locationId: 2,
    })
    selection[0].items[0].locationId = 4
    expect(state.context('1:3').incoming[0].locationId).toBe(4)
    expect(state.context().incoming[0].quantity).toBe(100)
  })
  it('容量或测量不通过时不能确认，已选位置保留', async () => {
    const response = valid()
    response.data.measurements[0].problem = '实测面积超出±5%'
    response.data.placement.valid = false
    api.inboundPlacementPreview.mockResolvedValue(response)
    const { selection, state } = render()
    expect(await state.refresh()).toBe(false)
    expect(state.valid.value).toBe(false)
    expect(selection[0].items[0].locationId).toBe(2)
    expect(state.measurement('1:3')?.problem).toContain('±5%')
  })
  it('服务失败不会以旧的成功结果放行或清空库位', async () => {
    const { selection, state } = render()
    await state.refresh()
    api.inboundPlacementPreview.mockRejectedValueOnce(new Error('offline'))
    expect(await state.refresh()).toBe(false)
    expect(state.valid.value).toBe(false)
    expect(state.error.value).toContain('已选库位已保留')
    expect(selection[0].items[0].locationId).toBe(2)
  })
  it('较旧的预检响应不能覆盖新结果', async () => {
    const { state } = render()
    let finish!: (data: any) => void
    api.inboundPlacementPreview.mockImplementationOnce(
      () =>
        new Promise((resolve) => {
          finish = resolve
        })
    )
    const first = state.refresh()
    api.inboundPlacementPreview.mockResolvedValueOnce(valid(5))
    await state.refresh()
    finish(valid(2))
    await first
    await flushPromises()
    expect(state.preview.value?.incoming[0].locationId).toBe(5)
  })
})
