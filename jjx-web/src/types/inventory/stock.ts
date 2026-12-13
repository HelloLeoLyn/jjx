// 库存汇总查询参数
export interface StockQueryParams {
  pageNum?: number
  keyword?: string
  categoryId?: number
  materialMeta?: string
  materialForm?: string
  color?: string
  brand?: string
  attributeFilters?: string
  onlyHasStock?: boolean
  locationId?: string | number
  pageSize?: number
  itemType?: 'MATERIAL' | 'PRODUCT'
  materialCode?: string
  materialName?: string
  warehouseId?: string | number
  minQuantity?: number
  maxQuantity?: number
  lowStock?: boolean
  expiring?: boolean
  obsolete?: boolean
  createTimeStart?: string
  createTimeEnd?: string
}

// 库存汇总VO（按物料维度）
export interface StockVO {
  stockId: string
  inventoryItemId: string
  itemType: 'MATERIAL' | 'PRODUCT'
  itemTypeName: string
  sourceId: string
  materialId?: string
  materialCode: string
  materialName: string
  specification: string
  unit: string
  physicalQuantity?: number | null
  physicalUnit?: string | null
  reservedPhysicalQuantity?: number | null
  availablePhysicalQuantity?: number | null
  priceQuantity?: number | null
  priceUnit?: string | null
  inventoryArea?: number | null
  totalQuantity: number
  totalReserved: number
  availableQuantity: number
  totalCost: number
  avgUnitCost: number
  earliestExpiry?: string
  locationId?: string
  locationCode?: string
  locationName?: string
  safeStock?: number
  maxStock?: number
  lowStock?: boolean
  expiring?: boolean
  obsolete?: boolean
  daysToExpiry?: number
  updateTime: string
}

// 库存批次明细查询参数
export interface StockItemQueryParams {
  rollNo?: string
  rollOnly?: boolean
  positiveOnly?: boolean
  current?: number
  pageSize?: number
  inventoryItemId?: string
  materialId?: string
  materialCode?: string
  materialName?: string
  warehouseId?: string
  locationId?: string
  batchNo?: string
  status?: number
  createTimeStart?: string
  createTimeEnd?: string
}

// 库存批次明细VO
export interface StockItemVO {
  rollNo?: string
  rollWidthMm?: number
  originalRollLengthM?: number
  sourceInboundItemId?: string
  remainingRollLengthM?: number
  partialRoll?: boolean
  lastOutboundItemId?: string
  balanceQuantity?: number
  itemId: string
  inventoryItemId: string
  materialId?: string
  materialCode: string
  materialName: string
  specification: string
  unit: string
  warehouseId: string
  warehouseCode: string
  warehouseName: string
  locationId: string
  locationCode: string
  locationName: string
  /** 格内序号 1-99（dev-20261213-017）：仅找货标识，展示为「库位名称-序号」；空=未编号 */
  slotNo?: number | null
  batchNo: string
  productionDate?: string
  expiryDate?: string
  quantity: number
  reservedQuantity: number
  availableQuantity: number
  unitCost: number
  status: number
  statusName: string
  lastInboundTime?: string
  lastOutboundTime?: string
  createTime: string
  updateTime: string
  /**
   * 以下两列是展示派生值（dev-20260923-017）：由库存流水按批次聚合得到，
   * 不属于 inventory_stock_item 表字段（避免第二真源）。quantity 本身即“结存”。
   */
  receivedQuantity?: number
  issuedQuantity?: number
}

/** 库位格内序号占用（dev-20261213-017） */
export interface SlotOccupancy {
  slotNo: number
  itemId: string
  materialCode?: string
  materialName?: string
  batchNo?: string
  quantity?: number
}

/** 批次收发存汇总（流水派生：入库合计/出库合计/结存） */
export interface BatchFlowSummaryVO {
  batchNo: string
  receivedQuantity: number
  issuedQuantity: number
  balanceQuantity: number
}

// 库存汇总VO
export interface StockSummaryVO {
  lowStockMaterialCount?: number
  missingCostBatches?: number
  quantityByUnit?: Record<string, number>
  totalQuantity: number
  totalReservedQuantity: number
  totalAvailableQuantity: number
  totalCost: number
  materialCount: number
}

// 库存预警信息
export interface StockAlertInfo {
  lowStockCount: number
  expiringStockCount: number
  obsoleteStockCount: number
}

// 库存仪表板数据
export interface StockDashboardData {
  totalQuantity: number
  stockCount: number
  lowStockCount: number
  expiringStockCount: number
  obsoleteStockCount: number
}
