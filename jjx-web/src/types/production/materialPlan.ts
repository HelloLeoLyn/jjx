import type { ProductRequirement, RequirementLine, RequirementSupply } from './requirementPlan'

export interface SemiCoverageRow {
  productId?: number
  productCode?: string
  productName?: string
  materialId: number
  materialCode: string
  materialName: string
  unit?: string
  projectIds?: number[]
  projectCodes?: string[]
  projectNames?: string[]
  kind?: string
  demandQty?: number
  stockAvailable?: number
  allocatedQty?: number
  gapQty?: number
  supplies?: RequirementSupply[]
}

export interface SemiProjectCoverage {
  projectId: number
  projectName?: string
  demandQty?: number
  semiCoveredQty?: number
  remainingQty?: number
}

export interface MaterialPlan {
  sourceType: string
  sourceId: number
  itemId?: number
  sourceKey?: string
  sourceNo?: string
  sourceStatus?: string
  customerName?: string
  parentSourceNo?: string
  remark?: string
  productId?: number
  productCode?: string
  productName?: string
  productUnit?: string
  sourceQuantity?: number
  bomId?: number
  bomCode?: string
  bomVersion?: string
  workSpecVersionId?: number
  workSpecVersionNo?: string
  demandDate?: string
  warehouseId?: number
  warehouseName?: string
  consumptionOrder: string[]
  requestedQuantity?: number
  finishedConsume?: number
  remainingProductionQuantity?: number
  finished?: ProductRequirement
  semiCoverage: SemiCoverageRow[]
  semiProjectCoverage?: SemiProjectCoverage[]
  semiDemandQuantity?: number
  semiCoveredQuantity?: number
  semiConsume?: Record<string, number>
  materialLines: RequirementLine[]
  materialRows: Record<string, any>[]
  warnings?: string[]
  limitations?: string[]
  previewToken?: string
  savedPlanId?: number
  savedReserve?: boolean
  savedAt?: string
}

export interface MaterialPlanLine {
  materialId: number
  quantity: number
}

export interface MaterialPlanRequest {
  sourceType: 'salesOrder' | 'workOrder' | 'productionPlan' | string
  sourceId: number
  /** 仅计划预览：本次拆分下达数量。 */
  requestedQuantity?: number
  itemId?: number
  demandDate?: string | null
  warehouseId?: number | null
  finishedConsume?: number | null
  semiConsume?: Record<string, number> | null
  materials?: MaterialPlanLine[]
  reserve?: boolean
  previewToken?: string
}
