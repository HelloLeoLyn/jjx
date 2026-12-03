/** 多层制造净需求只读试算（dev-20261111-007 接入 D 阶段能力） */
export interface RequirementPreviewRequest {
  productId: number
  bomId?: number | null
  quantity: number
  demandDate?: string | null
  warehouseId?: number | null
}

export interface RequirementLine {
  materialId: number
  materialCode: string
  materialName: string
  stockUnit?: string | null
  make?: boolean | null
  subBomId?: number | null
  bomUnit?: string | null
  unitFactorExact?: string | null
  unitFactorBasis?: string | null
  demandDate?: string | null
  warehouseId?: number | null
  theoreticalQtyApprox?: number | null
  lossAppliedQtyApprox?: number | null
  aggregateQtyDisplay?: number | null
  stockOnHand?: number | null
  stockReserved?: number | null
  safeStock?: number | null
  availableForDemand?: number | null
  safeStockDeducted?: boolean | null
  productionSupply?: number | null
  purchaseSupply?: number | null
  plannedPurchaseSupply?: number | null
  allocatedStock?: number | null
  allocatedProduction?: number | null
  allocatedPurchase?: number | null
  makeGapQtyApprox?: number | null
  purchaseGapQtyApprox?: number | null
  supplies?: RequirementSupply[]
  sources?: RequirementSource[]
  gapQtyApprox?: number | null
  gapQtyDisplay?: number | null
  issueQty?: number | null
  minIssueQty?: number | null
  warnings?: string[]
  limitations?: string[]
}

export interface RequirementSummary {
  readOnly?: boolean
  stockWritten?: boolean
  confirmSupported?: boolean
  previewToken?: string
  note?: string
  productId?: number
  productCode?: string
  productName?: string
  productUnit?: string
  bomId?: number
  bomCode?: string
  requestedQuantity?: number
  demandDate?: string
  warehouseId?: number
  generatedAt?: string
  plannedPurchaseSupply?: number | null
  productRequirement?: ProductRequirement
  nodes?: RequirementNode[]
  lines: RequirementLine[]
  warnings?: string[]
  limitations?: string[]
}

export interface ProductRequirement {
  supplies?: RequirementSupply[]
  demandQuantity: number
  stockOnHand: number
  stockReserved: number
  safeStock: number
  safeStockDeducted: boolean
  availableForDemand: number
  allocatedStock: number
  productionQtyExact: string
  productionQtyApprox: number
}

export interface RequirementSource {
  sequence: number
  sourceBomId: number
  sourceBomCode: string
  sourceItemId: number
  sourceType: string
  subBomId?: number | null
  path: string
  appliedQtyInStockUnitExact: string
  allocatedStockExact: string
  allocatedProductionExact: string
  allocatedPurchaseExact: string
  gapQtyExact: string
}

export interface RequirementNode {
  nodeId: number
  bomId: number
  outputCode: string
  outputName: string
  outputUnit: string
  expandQtyApprox: number
}
export interface RequirementRecord {
  id: number
  requestNo: string
  status: string
  reason?: string | null
  demandQty: number
  demandDate: string
  createTime: string
}
export interface RequirementExecution {
  id: number
  nodeKey: string
  documentType: string
  documentId: number
  documentNo: string
  quantity: number
  unit: string
}
export interface RequirementAllocation {
  id: number
  nodeKey: string
  supplyType: string
  sourceId: number
  warehouseId?: number | null
  unit: string
  coveredQty: number
  occupiedQty: number
  consumedQty: number
  releasedQty: number
  status: string
}
export interface RequirementDetail {
  request: RequirementRecord
  summary: RequirementSummary
  allocations: RequirementAllocation[]
  executions: RequirementExecution[]
}
export interface RequirementConfirmRequest extends RequirementPreviewRequest {
  idempotencyKey: string
  previewToken: string
}
export interface RequirementExecutionRequest {
  actionKey: string
  nodeKey: string
  production?: Record<string, unknown>
  purchase?: Record<string, unknown>
}

export interface RequirementSupply {
  type: string
  sourceId: number
  sourceNo?: string | null
  warehouseId?: number | null
  locationId?: number | null
  batchNo?: string | null
  rollNo?: string | null
  availableDate?: string | null
  unit: string
  availableQty: number
}
