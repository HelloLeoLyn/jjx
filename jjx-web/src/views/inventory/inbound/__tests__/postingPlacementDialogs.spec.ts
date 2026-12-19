import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import Iqc from '../components/IqcPostingDialog.vue'
import Normal from '../components/ConfirmInboundDialog.vue'
import Leaf from '@/components/inventory/LocationLeafSelect.vue'
const api = vi.hoisted(() => ({
  getById: vi.fn(),
  confirm: vi.fn(),
  inboundPlacementPreview: vi.fn(),
  locationSlots: vi.fn(),
  push: vi.fn(),
}))
vi.mock('@/api/inventory/inbound', () => ({ inboundApi: api }))
vi.mock('@/api/inventory/location', () => ({ locationApi: api }))
vi.mock('@/api/inventory/warehouse', () => ({
  warehouseApi: { getAllEnabled: vi.fn().mockResolvedValue({ data: [] }) },
}))
vi.mock('@/api/inventory/stockItem', () => ({ stockItemApi: api }))
vi.mock('@/store/modules/user', () => ({ useUserStore: () => ({ userId: 9, nickName: '仓管' }) }))
vi.mock('vue-router', () => ({ useRouter: () => ({ push: api.push }) }))
vi.mock('@/components/inventory/RollReceiptPlanDialog.vue', () => ({
  default: { template: '<div />' },
}))
const stubs = {
  ElDialog: { template: '<section><slot /><footer><slot name="footer" /></footer></section>' },
  ElTable: { template: '<div><slot /></div>', props: ['data'] },
  ElTableColumn: { template: '<div />' },
  ElButton: {
    props: ['disabled', 'loading'],
    template: '<button :disabled="disabled || loading"><slot /></button>',
  },
  ElAlert: { props: ['title'], template: '<div>{{ title }}</div>' },
  LocationLeafSelect: {
    props: ['modelValue', 'warehouseId', 'placement'],
    emits: ['update:modelValue'],
    template: '<div />',
  },
  WarehouseSelector: true,
}
const wrappers: ReturnType<typeof mount>[] = []
function result(selections: any[]) {
  const incoming = selections.flatMap((o) =>
    [1, 2].map((itemId) => ({
      key: `${o.inboundId}:${itemId}`,
      warehouseId: o.inboundId,
      quantity: 100,
      unit: 'M',
      locationId: o.items.find((i: any) => i.itemId === itemId)?.locationId,
    }))
  )
  return {
    data: {
      incoming,
      measurements: incoming.map((row) => ({
        key: row.key,
        measured: 100,
        allowed: 100,
        unit: 'M',
        area: 31,
        problem: '',
      })),
      placement: {
        valid: incoming.every((row) => !!row.locationId),
        rows: incoming.map((row) => ({
          key: row.key,
          valid: !!row.locationId,
          capacityKnown: false,
          message: row.locationId ? '容量未设置，需现场确认' : '请选择库位',
        })),
      },
    },
  }
}
beforeEach(() => {
  vi.clearAllMocks()
  api.getById.mockImplementation((id: string) =>
    Promise.resolve({
      data: {
        inboundId: id,
        inboundNo: `IN${id}`,
        warehouseId: id,
        warehouseName: `仓${id}`,
        items: [1, 2].map((itemId) => ({
          itemId: String(itemId),
          materialCode: `M${itemId}`,
          materialName: '膜',
          quantity: 100,
          acceptedQuantity: 100,
          unit: 'M',
        })),
      },
    })
  )
  api.inboundPlacementPreview.mockImplementation(async (rows) => result(rows))
  api.confirm.mockResolvedValue({ data: true })
  api.locationSlots.mockResolvedValue({ data: [] })
})
afterEach(() => wrappers.splice(0).forEach((w) => w.unmount()))
async function render(component: any, props: any) {
  const w = mount(component, { props, global: { stubs, directives: { loading: () => {} } } })
  wrappers.push(w)
  await flushPromises()
  return { w, vm: (w.vm as any).$.setupState }
}
const button = (w: ReturnType<typeof mount>, text: string) =>
  w.findAll('button').find((b) => b.text() === text)!
describe('确认入库弹窗统一选位', () => {
  it('IQC 无隔离时按钮只叫确认入库；批量应用传每行库位并再次预检', async () => {
    const { w, vm } = await render(Iqc, { visible: true, inboundId: 1, inboundNo: 'IN1' })
    expect(button(w, '确认入库')).toBeDefined()
    expect(button(w, '确认入库').attributes('disabled')).toBeDefined()
    w.getComponent(Leaf).vm.$emit('update:modelValue', '8')
    await nextTick()
    await button(w, '应用到全部').trigger('click')
    await flushPromises()
    expect(vm.items.map((r: any) => r.locationId)).toEqual(['8', '8'])
    await vm.placement.refresh()
    await nextTick()
    await button(w, '确认入库').trigger('click')
    await flushPromises()
    expect(api.confirm).toHaveBeenCalledWith('1', '9', '仓管', {
      items: [
        { itemId: 1, locationId: 8 },
        { itemId: 2, locationId: 8 },
      ],
    })
    expect(api.inboundPlacementPreview.mock.calls.length).toBeGreaterThan(1)
  })
  it('IQC 容量预检失败时不调用过账，保留两行已选位置', async () => {
    const { vm } = await render(Iqc, { visible: true, inboundId: 1 })
    vm.items.forEach((r: any) => {
      r.locationId = '8'
    })
    await nextTick()
    api.inboundPlacementPreview.mockImplementationOnce(async (rows) => {
      const r = result(rows)
      r.data.placement.valid = false
      r.data.placement.rows.forEach((row) => {
        row.valid = false
        row.message = '超过位置容量'
      })
      return r
    })
    await vm.confirm()
    expect(api.confirm).not.toHaveBeenCalled()
    expect(vm.items.every((r: any) => r.locationId === '8')).toBe(true)
  })
  it('普通批量入库按仓库应用，格内序号和按单分组协议保留', async () => {
    const { w, vm } = await render(Normal, {
      visible: true,
      orders: [
        { inboundId: '1', warehouseId: '1' },
        { inboundId: '2', warehouseId: '2' },
      ],
    })
    vm.bulkWarehouseId = '1'
    vm.bulkLocationId = '8'
    vm.selectedRows = vm.rows
    vm.applyBulkToSelected()
    expect(
      vm.rows.filter((r: any) => r.warehouseId === '1').every((r: any) => r.locationId === '8')
    ).toBe(true)
    expect(vm.rows.filter((r: any) => r.warehouseId === '2').every((r: any) => !r.locationId)).toBe(
      true
    )
    vm.rows
      .filter((r: any) => r.warehouseId === '2')
      .forEach((r: any) => {
        r.locationId = '9'
      })
    vm.rows[0].slotNo = 3
    await nextTick()
    await vm.placement.refresh()
    await vm.submit()
    expect(w.emitted('confirm')?.[0]?.[0]).toEqual([
      {
        inboundId: '1',
        items: [
          { itemId: 1, locationId: 8, slotNo: 3 },
          { itemId: 2, locationId: 8, slotNo: undefined },
        ],
      },
      {
        inboundId: '2',
        items: [
          { itemId: 1, locationId: 9, slotNo: undefined },
          { itemId: 2, locationId: 9, slotNo: undefined },
        ],
      },
    ])
  })
})
