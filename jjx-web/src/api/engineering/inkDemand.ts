import request from '@/utils/request'
import type { R } from '@/types'
import type { InkLedgerBatch } from './inkLedger'
export interface InkDemandLine {
  lineId: number
  colorNo: string
  demandGrams: number
  remainingGrams: number
  fulfilledGrams?: number
  receivedGrams?: number
  availableGrams?: number
  gapGrams?: number
  reservedGrams?: number
}
export interface InkDemand {
  demandId: number
  demandNo: string
  sourceType: string
  sourceId?: number
  sourceNo: string
  nature: string
  status: string
  remark?: string
  closeReason?: string
  createBy: string
  lines: InkDemandLine[]
}
export interface InkReservation {
  reservationId: number
  lineId: number
  batchId: number
  grams: number
  colorNo: string
  demandNo: string
  createBy: string
}
export interface DemandBatch extends InkLedgerBatch {
  reservedGrams: number
  freeGrams: number
  reservations: InkReservation[]
}
export interface InkGap {
  colorNo: string
  needGrams: number
  availableGrams: number
  gapGrams: number
}
export interface InkDemandCreate {
  sourceType: string
  sourceId?: number
  sourceNo?: string
  nature: string
  requestId: string
  remark: string
  lines: { colorNo: string; grams: number }[]
}
const base = '/engineering/printing/ink-demands'
export const inkDemandApi = {
  list: (params: { keyword?: string; pageNum?: number; pageSize?: number }) =>
    request.get<R<{ records: InkDemand[]; total: number }>>(base, { params }),
  detail: (id: number) => request.get<R<InkDemand>>(`${base}/${id}`),
  create: (input: InkDemandCreate) => request.post<R<InkDemand>>(base, input),
  orderColors: (id: number) => request.get<R<string[]>>(`${base}/orders/${id}/colors`),
  gaps: () => request.get<R<InkGap[]>>(`${base}/gaps`),
  reservations: () => request.get<R<InkReservation[]>>(`${base}/reservations`),
  batches: (id: number) => request.get<R<DemandBatch[]>>(`${base}/lines/${id}/batches`),
  reserve: (id: number, input: { batchId: number; grams: number; requestId: string }) =>
    request.post<R<void>>(`${base}/lines/${id}/reservations`, input),
  allocate: (
    id: number,
    input: { batchId?: number; ledgerId?: number; grams: number; requestId: string }
  ) => request.post<R<void>>(`${base}/lines/${id}/allocations`, input),
  close: (id: number, reason: string) => request.post<R<void>>(`${base}/${id}/close`, { reason }),
}
