// 库位相关类型定义

// 库位基本信息
export interface InventoryStorageLocation {
  locationId: number
  locationCode: string
  locationName: string
  warehouseId: number
  parentId?: number | null
  capacityEnabled?: boolean
  capacityUnit?: string | null
  width?: number | null
  height?: number | null
  depth?: number | null
  sortOrder?: number
  usedCapacity?: number | null
  warehouseName: string
  areaCode: string
  shelfCode: string
  levelCode: string
  positionCode: string
  locationType: string
  capacity: number | null
  currentQuantity: number
  status: string
  remark: string
  createTime: string
  updateTime: string
}

// 库位查询参数
export interface InventoryStorageLocationQueryParams {
  pageNum: number
  pageSize: number
  locationCode?: string
  locationName?: string
  locationType?: string
  warehouseId?: number | undefined
  areaCode?: string
  status?: string
}

// 库位保存DTO（2026-12-13 dev-20261213-016：名称/编码由区/架/层/格段生成，临时位走 tempName）
export interface StorageLocationSaveDTO {
  parentId?: number | null
  capacityEnabled?: boolean
  capacityUnit?: string | null
  width?: number | null
  height?: number | null
  depth?: number | null
  sortOrder?: number
  warehouseId: number
  /** 区：A-Z */
  areaCode?: string
  /** 架/层/格：两位数字，可逐级留空 */
  shelfCode?: string | null
  levelCode?: string | null
  positionCode?: string | null
  /** 临时位名称（locationType=temp） */
  tempName?: string
  locationType: string
  capacity: number | null
  status: string
  remark: string
  /** 兼容直连接口：与段生成结果不一致会被后端拒绝 */
  locationCode?: string
  locationName?: string
}

// 库位更新DTO
export interface StorageLocationUpdateDTO extends StorageLocationSaveDTO {
  locationId: number | undefined
}

export interface LocationBalance {
  unit: string
  received: number
  issued: number
  quantity: number
  reserved: number
}
export interface LocationNode extends InventoryStorageLocation {
  leaf: boolean
  hasChildren: boolean
  path: string
  balances: LocationBalance[]
  children: LocationNode[]
}
export interface LocationLeafOption {
  locationId: number
  locationCode: string
  locationName: string
  warehouseId?: number
  parentId?: number | null
  status?: string
}
export interface LocationBatch {
  item_id: number
  material_code: string
  material_name: string
  batch_no: string
  quantity: number
  reserved_quantity: number
  unit: string
  roll_no?: string
}
export interface LocationSubdivision {
  children: { locationName: string; locationCode: string }[]
  allocations: { stockItemId: number; childIndex: number; quantity: number }[]
  confirmed: boolean
}

/** 试放只读请求；不占位、不写库存。数量必须与库存记账单位一致。 */
export interface LocationIncoming {
  key: string
  warehouseId: number
  locationId?: number | null
  materialCode?: string
  unit?: string
  quantity: number
  fromWarehouseId?: number
  fromLocationId?: number
}
export interface LocationPlacementOption extends LocationLeafOption {
  occupied: boolean
  sameMaterial: boolean
  disabled: boolean
  reason: string
  capacityKnown: boolean
  capacityText: string
  occupancyText: string
  rank: number
}
export interface LocationRowCheck {
  key: string
  locationId?: number
  valid: boolean
  capacityKnown: boolean
  message: string
}
export interface LocationPlanCheck {
  valid: boolean
  rows: LocationRowCheck[]
  checkedAt: string
}
export interface LocationOptionsRequest {
  warehouseId: number
  incoming: LocationIncoming[]
  focusKey?: string
  keyword?: string
  filter?: 'recommended' | 'empty' | 'same' | 'all'
  offset?: number
  limit?: number
  includeIds?: number[]
}
export interface InboundPlacementSelection {
  inboundId: number
  items: { itemId: number; locationId?: number }[]
}
export interface InboundPlacementPreview {
  incoming: LocationIncoming[]
  measurements: {
    key: string
    measured: number
    allowed: number
    unit: string
    area?: number
    problem: string
  }[]
  placement: LocationPlanCheck
}
