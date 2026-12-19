import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount, shallowMount } from '@vue/test-utils'
import { nextTick } from 'vue'
import ElementPlus, { ElMessage } from 'element-plus'
import OrderFormDialog from '../components/OrderFormDialog.vue'
import PurchaseItemTable from '../components/PurchaseItemTable.vue'
import MaterialSelector from '@/components/Selector/MaterialSelector.vue'

const api = vi.hoisted(() => ({ addOrder: vi.fn(), updateOrder: vi.fn(), generateOrderNo: vi.fn(), getOrder: vi.fn(), previewOrderPricing: vi.fn() }))
const defaults = vi.hoisted(() => ({ getPurchaseMaterialDefault: vi.fn(), getPurchaseUnitOptions: vi.fn(), savePurchaseMaterialDefault: vi.fn() }))
const materialSearch = vi.hoisted(() => vi.fn())
vi.mock('@/api/purchase/order', () => api)
vi.mock('@/api/purchase/orderEntry', async (original) => ({ ...(await original<typeof import('@/api/purchase/orderEntry')>()), ...defaults }))
vi.mock('@/api/inventory/material', () => ({ materialApi: { search: materialSearch } }))

const units = [{ value: '㎡', label: '平方米' }, { value: 'PCS', label: '件' }, { value: 'ROLL', label: '卷' }]
const material = {
  materialId: 9001, materialCode: 'RM003M', materialName: '3M98980', supplierMaterialName: '3M胶',
  specification: '1.2*100mm', unit: 'PCS', widthMm: 120, lengthMm: 200,
}
const row = () => ({ materialId: undefined, materialCode: '', materialName: '', supplierMaterialName: '', materialSpec: '',
  unit: 'PCS', purchaseUnit: 'PCS', priceUnit: 'PCS', purchaseQuantity: 0, quantity: 0, unitPrice: 0, taxRate: 13, amount: 0 })
const wrappers: any[] = []
const form = () => {
  const w = shallowMount(OrderFormDialog, {
    props: { visible: false },
    global: { renderStubDefaultSlot: true },
  })
  wrappers.push(w)
  return { w, vm: w.vm as any }
}

beforeEach(() => {
  Object.values(api).forEach(f => f.mockReset())
  Object.values(defaults).forEach(f => f.mockReset())
  materialSearch.mockReset().mockResolvedValue({ code: 200, data: { records: [] } })
  api.generateOrderNo.mockResolvedValue({ data: 'PO-TEST' })
  api.previewOrderPricing.mockResolvedValue({ data: { orderAmount: 0, orderTax: 0, orderTotalAmount: 0, items: [] } })
  defaults.getPurchaseUnitOptions.mockResolvedValue({ data: units })
  defaults.getPurchaseMaterialDefault.mockResolvedValue({ data: {
    configured: true, unit: 'PCS', purchaseUnit: 'PCS', priceUnit: 'PCS',
    rollWidthMm: 120, rollLengthM: 0.2, pieceWidthMm: 120, pieceLengthMm: 200, allowedUnits: ['PCS'],
  } })
})
afterEach(() => { wrappers.splice(0).forEach(w => w.unmount()); vi.restoreAllMocks() })

describe('采购订单新建物料与完整物料回填', () => {
  it('采购行透传 create/select，清空仍走 materialChange，且显式外部候选不退化', async () => {
    const w = mount(PurchaseItemTable, {
      props: { items: [row()], materials: [], supplierId: '42', materialLoading: false, units },
      global: { plugins: [ElementPlus], directives: { hasPermi: { mounted() {} } } },
    })
    wrappers.push(w)
    await nextTick()
    await flushPromises()
    const selector = w.findComponent(MaterialSelector)
    expect(selector.props('external')).toBe(true)
    expect(selector.props('createPermissions')).toEqual(['inventory:material:add'])
    expect(selector.props('emptyText')).toContain('当前供应商下暂无匹配物料')
    selector.vm.$emit('create', '3M98980')
    selector.vm.$emit('select', material)
    selector.vm.$emit('change', null)
    await nextTick()
    expect(w.emitted('create')?.[0]).toEqual(['3M98980', 0])
    expect(w.emitted('materialSelect')?.[0]).toEqual([material, 0])
    expect(w.emitted('materialChange')?.[0]).toEqual([undefined, 0])
  })

  it('行内新建物料打开公共建档弹窗，预设关键字与当前供应商；取消无副作用', async () => {
    const { w, vm } = form()
    vm.form.supplierId = '42'
    vm.form.supplierName = '深圳市立凡硅胶制品有限公司'
    const beforeItems = JSON.parse(JSON.stringify(vm.form.items))
    const beforeMaterials = [...vm.supplierMaterials]
    vm.handleMaterialCreate('3M98980', 0)
    await nextTick()
    const dialog = w.findComponent({ name: 'MaterialFormDialog' })
    expect(dialog.exists()).toBe(true)
    expect(dialog.props('modelValue')).toBe(true)
    expect(dialog.props('presetData')).toEqual({
      materialName: '3M98980', supplierId: 42, supplierName: '深圳市立凡硅胶制品有限公司',
    })
    expect(vm.form.items).toEqual(beforeItems)
    expect(vm.supplierMaterials).toEqual(beforeMaterials)
    dialog.vm.$emit('update:modelValue', false)
    await nextTick()
    expect(vm.materialFormVisible).toBe(false)
    expect(vm.form.items).toEqual(beforeItems)
    expect(vm.supplierMaterials).toEqual(beforeMaterials)
  })

  it('选择已有物料按完整对象回填规格、单位、采购/报价单位与尺寸，不依赖候选表二次查找', async () => {
    const { vm } = form()
    vm.form.supplierId = undefined
    vm.supplierMaterials = []
    vm.handleMaterialSelect(material, 0)
    await flushPromises()
    expect(vm.form.items[0]).toMatchObject({
      materialId: 9001, materialCode: 'RM003M', materialName: '3M98980', supplierMaterialName: '3M胶',
      materialSpec: '1.2*100mm', unit: 'PCS', purchaseUnit: 'PCS', priceUnit: 'PCS',
      rollWidthMm: 120, pieceWidthMm: 120, pieceLengthMm: 200,
    })
    expect(vm.supplierMaterials).toEqual([])
  })

  it('保留按 materialId 的兼容路径，候选缺失时不伪造规格', async () => {
    const { vm } = form()
    vm.form.supplierId = '42'
    vm.supplierMaterials = [material]
    vm.handleMaterialChange(9001, 0)
    await flushPromises()
    expect(vm.form.items[0]).toMatchObject({ materialId: 9001, materialSpec: '1.2*100mm', unit: 'PCS' })
    vm.handleMaterialChange(9999, 0)
    await flushPromises()
    expect(vm.form.items[0]).toMatchObject({
      materialId: undefined, materialSpec: '', unit: '', purchaseUnit: '', priceUnit: '',
    })
  })

  it('新建物料保存成功后自动选入当前行，并刷新当前供应商物料列表', async () => {
    const { vm } = form()
    vm.form.supplierId = '42'
    vm.form.supplierName = '深圳市立凡硅胶制品有限公司'
    materialSearch.mockResolvedValue({ code: 200, data: { records: [material] } })
    vm.handleMaterialCreate('3M98980', 0)
    vm.handleMaterialCreated(material)
    await flushPromises()
    expect(vm.materialFormVisible).toBe(false)
    expect(vm.form.items[0]).toMatchObject({
      materialId: 9001, materialCode: 'RM003M', materialName: '3M98980', materialSpec: '1.2*100mm', unit: 'PCS',
    })
    expect(vm.supplierMaterials.some((item: any) => item.materialId === 9001)).toBe(true)
    expect(materialSearch).toHaveBeenCalledWith(expect.objectContaining({ supplierId: 42, pageNum: 1, pageSize: 10 }))
    expect(defaults.getPurchaseMaterialDefault).toHaveBeenCalledWith(42, 9001)
  })

  it('重复物料、清空与移除不残留旧规格和旧品名', async () => {
    const { vm } = form()
    vm.form.items = [
      { ...row(), materialId: 9001, materialCode: 'RM003M', materialName: '3M98980', materialSpec: '1.2*100mm' },
      row(),
    ]
    const warning = vi.spyOn(ElMessage, 'warning').mockImplementation(() => ({} as any))
    vm.handleMaterialSelect(material, 1)
    await flushPromises()
    expect(warning).toHaveBeenCalledWith(expect.stringContaining('已在明细中'))
    expect(vm.form.items[1]).toMatchObject({ materialId: undefined, materialSpec: '', supplierMaterialName: '' })
    vm.form.items[0].supplierMaterialName = '3M胶'
    vm.handleMaterialChange(undefined, 0)
    expect(vm.form.items[0]).toMatchObject({
      materialId: undefined, materialSpec: '', supplierMaterialName: '', unit: '', purchaseUnit: '', priceUnit: '',
    })
    vm.removeItem(0)
    await flushPromises()
    expect(vm.form.items).toHaveLength(1)
  })
})
