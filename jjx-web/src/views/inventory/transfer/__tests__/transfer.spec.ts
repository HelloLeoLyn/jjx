import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import TransferPage from '../index.vue'
import { LocationStatusEnum, TransferOrderStatusEnum } from '@/enums/inventory'

const api = vi.hoisted(() => ({
  list: vi.fn(),
  locations: vi.fn(),
  stockOptions: vi.fn(),
  create: vi.fn(),
  getAllEnabled: vi.fn(),
  checkPlacement: vi.fn(),
}))
vi.mock('@/api/inventory/transfer', () => ({ transferApi: api }))
vi.mock('@/api/inventory/location', () => ({ locationApi: api }))
vi.mock('@/components/inventory/LocationLeafSelect.vue', () => ({
  default: { props: ['placement'], template: '<div />' },
}))
vi.mock('@/api/inventory/warehouse', () => ({ warehouseApi: api }))
const wrappers: VueWrapper[] = []
const leaf = (id = 2) => ({
  locationId: id,
  path: `已有位置${id}`,
  status: LocationStatusEnum.NORMAL.value,
  leaf: true,
  children: [],
})
const batch = {
  item_id: 41,
  material_code: 'P01',
  material_name: '成品',
  batch_no: 'B1',
  quantity: 10,
  reserved_quantity: 2,
  unit: 'PCS',
}
function render() {
  const wrapper = mount(TransferPage, {
    global: {
      plugins: [ElementPlus],
      directives: { hasPermi: () => {} },
      stubs: { pagination: true },
    },
  })
  wrappers.push(wrapper)
  return wrapper
}
beforeEach(() => {
  vi.clearAllMocks()
  api.list.mockResolvedValue({ data: { records: [], total: 0 } })
  api.getAllEnabled.mockResolvedValue({ data: [{ warehouseId: 1, warehouseName: '原料仓' }] })
  api.locations.mockResolvedValue({ data: [leaf()] })
  api.stockOptions.mockResolvedValue({ data: [batch] })
  api.create.mockResolvedValue({ data: '91' })
  api.checkPlacement.mockResolvedValue({ data: { valid: true, rows: [] } })
})
afterEach(() => {
  wrappers.splice(0).forEach((w) => w.unmount())
  document.body.innerHTML = ''
})

describe('普通移库真实页面', () => {
  it('提交精确库存行与两个库位，不依赖materialId，兼容成品与同仓移库', async () => {
    const page = render()
    await flushPromises()
    const vm = page.vm as any
    await vm.handleCreate()
    await flushPromises()
    vm.createForm.fromWarehouseId = '1'
    vm.createForm.toWarehouseId = '1'
    await vm.handleFromWarehouseChange()
    await vm.handleToWarehouseChange()
    vm.createForm.fromLocationId = '2'
    vm.createForm.toLocationId = '3'
    await vm.handleSourceLocationChange()
    await flushPromises()
    vm.createForm.items = [{ sourceStockItemId: '41', quantity: 3 }]
    await vm.handleCreateSubmit()
    await flushPromises()
    expect(api.create).toHaveBeenCalledWith(
      expect.objectContaining({
        fromWarehouseId: '1',
        toWarehouseId: '1',
        fromLocationId: '2',
        toLocationId: '3',
        items: [{ sourceStockItemId: '41', quantity: 3 }],
      })
    )
    expect(api.create.mock.calls[0][0].items[0]).not.toHaveProperty('materialId')
  })
  it('只允许启用末级库位；切源库位清空旧选批，预留耗尽批次不可选', async () => {
    api.locations.mockResolvedValue({
      data: [
        leaf(),
        { ...leaf(3), status: LocationStatusEnum.DISABLED.value },
        { ...leaf(4), leaf: false, children: [leaf(5)] },
        { ...leaf(6), leaf: false, status: LocationStatusEnum.DISABLED.value, children: [leaf(7)] },
      ],
    })
    api.stockOptions.mockResolvedValue({
      data: [batch, { ...batch, item_id: 42, reserved_quantity: 10 }],
    })
    const page = render()
    await flushPromises()
    const vm = page.vm as any
    vm.createForm.fromWarehouseId = '1'
    await vm.handleFromWarehouseChange()
    expect(vm.sourceLeaves.map((r: any) => r.locationId)).toEqual([2, 5])
    vm.createForm.fromLocationId = '2'
    vm.createForm.items = [{ sourceStockItemId: '99', quantity: 4 }]
    await vm.handleSourceLocationChange()
    expect(vm.createForm.items).toEqual([{ sourceStockItemId: '', quantity: 0 }])
    expect(vm.batchOptions.map((r: any) => r.item_id)).toEqual([41])
  })
  it('旧请求迟到与弹窗关闭后不能回填源批次', async () => {
    let first!: (v: any) => void
    api.stockOptions
      .mockImplementationOnce(
        () =>
          new Promise((resolve) => {
            first = resolve
          })
      )
      .mockResolvedValueOnce({ data: [{ ...batch, item_id: 42 }] })
    const page = render()
    await flushPromises()
    const vm = page.vm as any
    vm.createForm.fromLocationId = '2'
    const earlier = vm.handleSourceLocationChange()
    vm.createForm.fromLocationId = '3'
    await vm.handleSourceLocationChange()
    first({ data: [batch] })
    await earlier
    expect(vm.batchOptions[0].item_id).toBe(42)
    let late!: (v: any) => void
    api.stockOptions.mockImplementationOnce(
      () =>
        new Promise((resolve) => {
          late = resolve
        })
    )
    const pending = vm.handleSourceLocationChange()
    vm.clearSelection()
    late({ data: [batch] })
    await pending
    expect(vm.batchOptions).toEqual([])
  })
  it('读取失败清空旧选项；未选具体批次不能保存', async () => {
    const page = render()
    await flushPromises()
    const vm = page.vm as any
    await vm.handleCreate()
    await flushPromises()
    vm.createForm.fromWarehouseId = '1'
    vm.createForm.toWarehouseId = '1'
    vm.createForm.fromLocationId = '2'
    vm.createForm.toLocationId = '3'
    vm.createForm.items = [{ sourceStockItemId: '', quantity: 3 }]
    await vm.handleCreateSubmit()
    expect(api.create).not.toHaveBeenCalled()
    vm.batchOptions = [batch]
    api.stockOptions.mockRejectedValueOnce(new Error('failed'))
    await vm.handleSourceLocationChange()
    expect(vm.batchOptions).toEqual([])
  })
  it('数字状态按枚举显示；已完成单无重复收发或取消按钮', async () => {
    api.list.mockResolvedValue({
      data: {
        records: [
          {
            transferId: '1',
            transferNo: 'TR01',
            orderStatus: TransferOrderStatusEnum.COMPLETED.value,
          },
        ],
        total: 1,
      },
    })
    const page = render()
    await flushPromises()
    expect(page.text()).toContain('已完成')
    expect(page.text()).not.toContain('确认调出')
    expect(page.text()).not.toContain('确认调入')
    expect(page.text()).not.toContain('取消')
  })
  it('目标库位整批容量不足时保留选择并阻断创建', async () => {
    api.checkPlacement.mockResolvedValueOnce({
      data: { valid: false, rows: [{ valid: false, message: '超过位置容量：A区' }] },
    })
    const page = render()
    await flushPromises()
    const vm = page.vm as any
    await vm.handleCreate()
    await flushPromises()
    vm.createForm.fromWarehouseId = '1'
    vm.createForm.toWarehouseId = '1'
    await vm.handleFromWarehouseChange()
    vm.createForm.fromLocationId = '2'
    vm.createForm.toLocationId = '3'
    await vm.handleSourceLocationChange()
    vm.createForm.items = [{ sourceStockItemId: '41', quantity: 3 }]
    await vm.handleCreateSubmit()
    expect(api.create).not.toHaveBeenCalled()
    expect(vm.createForm.toLocationId).toBe('3')
    expect(vm.placementProblem).toContain('A区')
    expect(api.checkPlacement.mock.calls[0][0][0]).toMatchObject({
      quantity: 3,
      unit: 'PCS',
      fromLocationId: 2,
    })
  })
})
