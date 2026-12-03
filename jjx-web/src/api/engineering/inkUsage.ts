import request from '@/utils/request'
import type { R } from '@/types'

/** 工单用墨记录（dev-20261203-009）：只增不改，登记即扣减罐剩余量。 */
export interface InkUsage {
  usageId: number
  orderId: number
  orderNo?: string | null
  batchId: number
  tankNo: string
  colorNo: string
  grams: number
  usedBy: string
  usedAt: string
  remark?: string | null
}

export const inkUsageApi = {
  list: (orderId: number) => request.get<R<InkUsage[]>>('/engineering/printing/ink-usages', { params: { orderId } }),
  record: (data: { requestId: string; orderId: number; batchId: number; grams: number; remark?: string }) =>
    request.post<R<InkUsage>>('/engineering/printing/ink-usages', data),
}
