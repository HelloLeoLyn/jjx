import request from '@/utils/request'
import type { PurchaseEntryItem, PurchaseUnitOption } from './orderEntry'
/** 需求物料 ← 制造 BOM 版本 ← 可采购物料；状态异常时保持待确认，不由前端猜。 */
export interface PlanMaterialRelation {
  status: 'OK' | 'MISSING_BOM' | 'AMBIGUOUS' | string
  sourceMaterialId?: number | null
  sourceMaterialCode?: string | null
  sourceMaterialName?: string | null
  sourceMaterialSpec?: string | null
  sourceUnit?: string | null
  sourceQuantity?: number | null
  bomId?: number | null
  bomCode?: string | null
  bomVersion?: string | null
  bomApproveStatus?: number | null
  bomApproveStatusLabel?: string | null
  purchaseMaterialId?: number | null
  purchaseMaterialCode?: string | null
  purchaseMaterialName?: string | null
  purchaseMaterialSpec?: string | null
  purchaseUnit?: string | null
  purchaseQuantity?: number | null
  conversionQuantity?: number | null
  conversionText?: string | null
  message?: string | null
}
export interface PlanRow extends PurchaseEntryItem {
  key: string
  supplierId?: number
  supplierName?: string
  demandQuantity?: number | null
  demandUnit?: string
  currentStock?: number | null
  availableStock?: number | null
  inTransit?: number | null
  contextError?: string
  contextLoading?: boolean
  reason: string
  priority: string
  sourceAlertIds: number[]
  needDate?: string
  linkedOrderNo?: string
  /** 上次采购价（最近一张已批准订单该物料单价，dev-20261113-010） */
  lastPrice?: number | null
  /** 物料档案标准价（dev-20261113-010） */
  standardPrice?: number | null
  procurement?: PlanProcurementScheme
  materialRelation?: PlanMaterialRelation
  bomRelation?: PlanMaterialRelation
}
export type PlanPurchaseItem = Omit<PlanRow, 'procurement'>
export interface PlanProcurementScheme {
  purchase: PlanPurchaseItem
  expectedDeliveryDate?: string
  status: string
  coveredQuantity: number | null
  remainingQuantity: number | null
  message: string
  materialRelation?: PlanMaterialRelation
}
export interface PlanSchemePreview {
  item: PurchaseEntryItem
  supplierName?: string
  status: string
  coveredQuantity: number | null
  remainingQuantity: number | null
  message: string
  materialRelation?: PlanMaterialRelation
}
export interface PlanOrderSeed {
  supplierId: number
  supplierName: string
  expectedDeliveryDate?: string
  urgentFlag: boolean
  items: PurchaseEntryItem[]
}
export interface SavedPurchaseOrder {
  orderNo: string
  items: PurchaseEntryItem[]
}
export const getPlanUnits = () =>
  request.get<{ data: PurchaseUnitOption[] }>('/purchase/plan/unit-options')
export const getPlanMaterial = (id: number, demandQuantity?: number | null) =>
  request.get<{ data: Partial<PlanRow> }>(`/purchase/plan/material/${id}`, {
    params: demandQuantity == null ? undefined : { demandQuantity },
  })
/** 参考价（上次采购价 + 物料标准价），dev-20261113-010 */
export const getReferencePrices = (materialIds: number[]) =>
  request.get<{
    data: Record<string, { lastPrice?: number | null; lastPriceUnit?: string; lastPriceTaxInclusive?: boolean; lastTaxRate?: number | null; standardPrice?: number | null }>
  }>('/purchase/order/reference-price', { params: { materialIds: materialIds.join(',') } })
export const previewPlanQuantity = (item: Partial<PurchaseEntryItem>) =>
  request.post<{ data: PurchaseEntryItem }>('/purchase/plan/quantity-preview', item)
export const previewPlanScheme = (data: {
  sourceMaterialId: number
  demandQuantity?: number | null
  supplierId?: number
  needDate?: string
  expectedDeliveryDate?: string
  item: Partial<PurchaseEntryItem>
}) => request.post<{ data: PlanSchemePreview }>('/purchase/plan/scheme-preview', data)
