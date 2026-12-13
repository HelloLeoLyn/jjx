import request from '@/utils/request'
import type { R } from '@/types'
import type { OrderHandoverPreview } from '@/types/sales/handover'

/** 订单交接确认（dev-20261213-003）。 */
export const orderHandoverApi = {
  preview(orderId: number) {
    return request.get<R<OrderHandoverPreview>>(`/sales/orders/${orderId}/handover`)
  },
  save(orderId: number, data: { note?: string; items: { itemId: number; needSample: number }[] }) {
    return request.put<R<void>>(`/sales/orders/${orderId}/handover`, data)
  },
  retrySamples(orderId: number) {
    return request.post<R<OrderHandoverPreview>>(`/sales/orders/${orderId}/handover/sample-retry`)
  },
  retryWorkItems(orderId: number) {
    return request.post<R<OrderHandoverPreview>>(`/sales/orders/${orderId}/handover/work-item-retry`)
  },
}
