import request from '@/utils/request'
import type { R } from '@/types'

/** 半成品台账行（dev-20261213-026） */
export interface SemiLedgerRow {
  materialId: number
  materialCode: string
  materialName: string
  productCode?: string
  productName?: string
  unit?: string
  opening: number
  inboundQuantity: number
  outboundQuantity: number
  closing: number
  lastMovementTime?: string
}

/** 半成品批次行 */
export interface SemiBatchRow {
  batchNo?: string
  warehouseId?: number
  locationId?: number
  locationName?: string
  quantity: number
  lastInboundTime?: string
  ageDays?: number
}

export const semiLedgerApi = {
  list(params: { start?: string; end?: string; keyword?: string }) {
    return request.get<R<SemiLedgerRow[]>>('/inventory/semi-ledger', { params })
  },
  batches(materialId: number) {
    return request.get<R<SemiBatchRow[]>>(`/inventory/semi-ledger/${materialId}/batches`)
  },
  /** 超龄批次（dev-20261213-034）：库龄达阈值仍有余量的半成品批次 */
  aged(days: number) {
    return request.get<R<SemiBatchRow[]>>('/inventory/semi-ledger/aged', { params: { days } })
  },
}
