import request from '@/utils/request'
import type { R } from '@/types'

/** 油墨账本（dev-20261213-007）：流水只增不改，结存=SUM(direction*grams)。 */
export interface InkLedgerSummary {
  colorNo: string
  batchCount: number
  inGrams: number
  outGrams: number
  adjustGrams: number
  balanceGrams: number
}
export interface InkLedgerBatch {
  batchId: number
  batchNo: string
  tankNo: string
  /** 小格号 1-99，空=整格（dev-20261216-021 展示补充）。 */
  slotNo?: number | null
  colorNo: string
  status: string
  revision: number
  remainingGrams: number
  inGrams: number
  outGrams: number
  adjustGrams: number
  balanceGrams: number
}
export interface InkLedgerRow {
  ledgerId: number
  batchId: number
  batchNo?: string
  tankNo?: string
  /** 小格号 1-99，空=整格（dev-20261216-021 展示补充）。 */
  slotNo?: number | null
  colorNo: string
  direction: number
  transactionType: string
  grams: number
  orderId?: number | null
  sourceType?: string | null
  sourceId?: number | null
  sourceNo?: string | null
  operatorName: string
  occurredAt: string
  requestId: string
  reverseOf?: number | null
  remark?: string | null
}
export interface InkLedgerAdjust {
  batchId: number
  targetGrams: number
  expectedRevision: number
  reason: string
}
const base = '/engineering/printing/ink-ledger'
export const inkLedgerApi = {
  summary: (keyword?: string) =>
    request.get<R<InkLedgerSummary[]>>(`${base}/summary`, { params: { keyword } }),
  batches: (colorNo: string) =>
    request.get<R<InkLedgerBatch[]>>(`${base}/batches`, { params: { colorNo } }),
  list: (params: {
    colorNo?: string
    batchId?: number
    pageNum?: number
    pageSize?: number
  }) => request.get<R<{ records: InkLedgerRow[]; total: number }>>(base, { params }),
  reconcile: () => request.get<R<Record<string, unknown>[]>>(`${base}/reconcile`),
  adjust: (data: InkLedgerAdjust) =>
    request.post<R<Record<string, unknown>>>(`${base}/adjust`, data),
  reverse: (ledgerId: number, reason: string) =>
    request.post<R<Record<string, unknown>>>(`${base}/${ledgerId}/reverse`, { reason }),
}
