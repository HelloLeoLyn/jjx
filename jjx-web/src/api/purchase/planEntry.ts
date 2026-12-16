import request from '@/utils/request'
import type { PurchaseEntryItem, PurchaseUnitOption } from './orderEntry'

/** 制造 BOM 链节点；逐叶显示版本与审批状态。 */
export interface PlanBomStep {
  bomId?: number | null
  bomCode?: string | null
  bomVersion?: string | null
  approveStatus?: number | null
  approveStatusLabel?: string | null
  outputMaterialId?: number | null
  outputMaterialCode?: string | null
  outputMaterialName?: string | null
}

/** BOM 组内的一个可采购叶物料，含数量、单位、换算与 BOM 链。 */
export interface PlanBomLeaf {
  materialId: number
  materialCode?: string | null
  materialName?: string | null
  specification?: string | null
  unit?: string | null
  quantity?: number | null
  unitQuantity?: number | null
  conversionFactor?: number | null
  conversionText?: string | null
  supplierId?: number | null
  supplierName?: string | null
  bomChain?: PlanBomStep[]
  bomChainTexts?: string[]
  bomChainText?: string | null
}

/** 需求物料 ← 制造 BOM 版本/链 ← 整组可采购叶物料；异常时保持待确认，不由前端猜。 */
export interface PlanMaterialRelation {
  status: 'OK' | 'MISSING_BOM' | 'AMBIGUOUS' | 'CYCLE' | string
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
  bomChain?: PlanBomStep[]
  leaves?: PlanBomLeaf[]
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
  purchaseMode?: 'self' | 'group'
}

export type PlanPurchaseItem = Omit<PlanRow, 'procurement'>

/** 一条实际可下单的采购明细（本料 1 条，BOM 组为每个叶物料 1 条）。 */
export interface PlanProcurementItem extends PlanPurchaseItem {
  leaf?: PlanBomLeaf
  status?: string
  message?: string
  /** 已由采购订单覆盖该明细，后续分组不得重复生成。 */
  ordered?: boolean
  linkedOrderNo?: string
}

export interface PlanProcurementScheme {
  purchase: PlanPurchaseItem
  /** 本料为 1 条；BOM 组为整组叶物料。 */
  items?: PlanProcurementItem[]
  expectedDeliveryDate?: string
  status: string
  coveredQuantity: number | null
  remainingQuantity: number | null
  message: string
  materialRelation?: PlanMaterialRelation
  mode?: 'self' | 'group'
}

export interface PlanSchemeItemPreview {
  supplierId?: number | null
  supplierName?: string | null
  item: PurchaseEntryItem
  status: string
  message?: string | null
}

export interface PlanSchemePreview {
  item?: PurchaseEntryItem | null
  supplierName?: string | null
  status: string
  coveredQuantity: number | null
  remainingQuantity: number | null
  message: string
  materialRelation?: PlanMaterialRelation
  items?: PlanSchemeItemPreview[]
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
  purchaseMode?: 'self' | 'group' | string
  item?: Partial<PurchaseEntryItem>
  groupItems?: { supplierId?: number; item: Partial<PurchaseEntryItem> }[]
}) => request.post<{ data: PlanSchemePreview }>('/purchase/plan/scheme-preview', data)
