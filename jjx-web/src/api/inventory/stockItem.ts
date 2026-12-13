import request from '@/utils/request'
import type { PageResult, R } from '@/types'
import type { StockItemQueryParams, StockItemVO, BatchFlowSummaryVO, SlotOccupancy } from '@/types/inventory/stock'

// 库存批次明细API
export const stockItemApi = {
  // 分页查询库存批次明细
  list(params: StockItemQueryParams) {
    return request.get<R<PageResult<StockItemVO>>>('/inventory/stock-item/list', {
      params,
    })
  },

  // 获取库存批次明细详情
  getById(itemId: string) {
    return request.get<R<StockItemVO>>(`/inventory/stock-item/${itemId}`)
  },

  // 根据物料ID查询批次明细
  getByMaterial(materialId: string) {
    return request.get<R<StockItemVO[]>>(`/inventory/stock-item/material/${materialId}`)
  },

  // 根据物料ID和仓库ID查询批次明细
  getByMaterialAndWarehouse(materialId: string, warehouseId: string) {
    return request.get<R<StockItemVO[]>>(
      `/inventory/stock-item/material/${materialId}/warehouse/${warehouseId}`
    )
  },

  /**
   * 批次收发存汇总（dev-20260923-017）：同一库存物品下每批次的 入库合计/出库合计/结存
   * 数据源 = 库存流水（唯一真源），不是批次表新增字段
   */
  batchSummary(inventoryItemId: string) {
    return request.get<R<BatchFlowSummaryVO[]>>('/inventory/stock-item/batch-summary', {
      params: { inventoryItemId },
    })
  },

  /** 设置/清除格内序号（1-99，同格唯一；只改找货标识，不动数量/成本/流水） */
  updateSlotNo(itemId: string, slotNo: number | null) {
    return request.put<R<boolean>>(`/inventory/stock-item/${itemId}/slot-no`, { slotNo })
  },

  /** 该库位已占用的格内序号（入库/移库选号时提示） */
  locationSlots(locationId: string) {
    return request.get<R<SlotOccupancy[]>>(`/inventory/stock-item/location/${locationId}/slots`)
  },
}

export interface RollFlow {
  transactionId: string
  stockItemId: string
  sourceItemId?: string
  sourceType?: string
  sourceNo?: string
  transactionType: string
  quantity: number
  beforeQuantity: number
  afterQuantity: number
  unitCost?: number
  transactionTime: string
}

export const rollApi = {
  area(widthMm: number, lengthM: number) {
    return request.get<R<number>>('/inventory/roll/area', { params: { widthMm, lengthM } })
  },
  flow(rollNo: string) {
    return request.get<R<RollFlow[]>>('/inventory/roll/flow', { params: { rollNo } })
  },
  returnRoll(data: { sourceOutboundItemId: string; rollNo: string; returnedLengthM: number; actualWeightKg?: number;
    warehouseId: string; locationId?: string; reason: string }) {
    return request.post<R<string>>('/inventory/roll/return', data)
  },
  reverseReturn(itemId: string, reason: string) {
    return request.post<R<string>>(`/inventory/roll/reverse-return/${itemId}`, null, { params: { reason } })
  },
  reverseIssue(itemId: string, reason: string) {
    return request.post<R<string>>(`/inventory/roll/reverse-issue/${itemId}`, null, { params: { reason } })
  },
}
