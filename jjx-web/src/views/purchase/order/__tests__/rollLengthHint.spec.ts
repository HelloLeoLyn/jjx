import { shallowMount } from '@vue/test-utils'
import { describe, expect, it, vi } from 'vitest'
import { needsRollLength } from '../components/rollLengthNeed'
import OrderFormDialog from '../components/OrderFormDialog.vue'

vi.mock('@/api/inventory/material', () => ({ materialApi: {} }))
const api = vi.hoisted(() => ({
  addOrder: vi.fn(),
  updateOrder: vi.fn(),
  generateOrderNo: vi.fn(),
  getOrder: vi.fn(),
  previewOrderPricing: vi.fn(),
}))
vi.mock('@/api/purchase/order', () => api)

describe('按卷采购缺每卷长度（dev-20261208-138）', () => {
  it('卷换米、按卷算面积/重量时缺卷长待补，实测重量与普通米数不提示', () => {
    const lengthArea = { mode: 'LENGTH_AREA' as const, physicalUnit: 'M', priceUnit: '㎡' }
    expect(needsRollLength({ purchaseUnit: 'ROLL', measurementPolicy: lengthArea })).toBe(true)
    expect(needsRollLength({ purchaseUnit: 'ROLL', measurementPolicy: { mode: 'ROLL_AREA', physicalUnit: 'ROLL', priceUnit: '㎡' } })).toBe(true)
    expect(needsRollLength({ purchaseUnit: 'ROLL', measurementPolicy: { mode: 'ROLL_WEIGHT', physicalUnit: 'ROLL', priceUnit: 'KG' } })).toBe(true)
    expect(needsRollLength({ purchaseUnit: 'ROLL', rollLengthM: 100, measurementPolicy: lengthArea })).toBe(false)
    expect(needsRollLength({ purchaseUnit: 'M', measurementPolicy: lengthArea })).toBe(false)
    expect(needsRollLength({ purchaseUnit: 'ROLL', measurementPolicy: { mode: 'MEASURED_WEIGHT', physicalUnit: 'ROLL', priceUnit: 'KG' } })).toBe(false)
    expect(needsRollLength({ purchaseUnit: 'ROLL' })).toBe(false)
  })

  it('缺卷长时行内先拦下，不发服务端预览', async () => {
    const wrapper = shallowMount(OrderFormDialog, { props: { visible: false, orderId: 55 } })
    const vm = wrapper.vm as any
    vm.form.items = [
      {
        itemId: 9, materialId: 11, unit: 'M', purchaseUnit: 'ROLL', priceUnit: '㎡',
        purchaseQuantity: 2, unitPrice: 45, taxRate: 13,
        measurementPolicy: { mode: 'LENGTH_AREA', physicalUnit: 'M', priceUnit: '㎡' },
      },
    ]
    const ok = await vm.calculateRowTotal(0, true)
    expect(ok).toBe(false)
    expect(vm.form.items[0].pricingError).toBe('请填写每卷长度(m)')
    expect(api.previewOrderPricing).not.toHaveBeenCalled()
    wrapper.unmount()
  })
})