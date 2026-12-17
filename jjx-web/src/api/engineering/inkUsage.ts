import request from '@/utils/request'
import type { R } from '@/types'

/** 工单用墨记录（dev-20261203-009）：只增不改，登记即扣减罐剩余量。 */
export interface InkUsage {
  usageId: number
  requestId?: string
  orderId?: number | null
  orderNo?: string | null
  batchId: number
  tankNo: string
  colorNo: string
  grams: number
  usedBy: string
  usedAt: string
  remark?: string | null
  usageKind?: 'USE' | 'RETURN' | string
  returnOfUsageId?: number | null
  sourceType?: string | null
  sourceId?: number | null
  sourceNo?: string | null
  sourceRoundNo?: number | null
  sourceProcessId?: number | null
  demandLineId?: number | null
  returnedGrams?: number | null
  returnableGrams?: number | null
  ledgerId?: number | null
}

export const inkUsageApi = {
  list: (orderId: number) => request.get<R<InkUsage[]>>('/engineering/printing/ink-usages', { params: { orderId } }),
  record: (data: { requestId: string; orderId: number; batchId: number; grams: number; remark?: string }) =>
    request.post<R<InkUsage>>('/engineering/printing/ink-usages', data),
  /** 打样用墨/退回记录：按真实样品单+轮次(+工序)读取。 */
  sampleList: (params: { sampleOrderId: number; roundNo: number; processId?: number }) =>
    request.get<R<InkUsage[]>>('/engineering/printing/ink-usages/sample', { params }),
  recordSample: (data: {
    requestId: string
    sampleOrderId: number
    roundNo: number
    processId: number
    lineId: number
    batchId: number
    grams: number
    remark?: string
  }) => request.post<R<InkUsage>>('/engineering/printing/ink-usages/sample', data),
  returnSample: (usageId: number, data: { requestId: string; grams: number; remark?: string }) =>
    request.post<R<InkUsage>>(`/engineering/printing/ink-usages/${usageId}/returns`, data),
}
