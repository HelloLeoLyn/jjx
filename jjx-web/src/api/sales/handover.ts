import request from '@/utils/request'
import type { R } from '@/types'
import type { HandoverEngineer, OrderHandoverPreview } from '@/types/sales/handover'

/** 订单交接确认（dev-20261213-003）。 */
export const orderHandoverApi = {
  preview(orderId: number) {
    return request.get<R<OrderHandoverPreview>>(`/sales/orders/${orderId}/handover`)
  },
  engineers() {
    return request.get<R<HandoverEngineer[]>>('/sales/orders/handover/engineers')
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
  retryAsyncEvents(orderId: number) {
    return request.post<R<OrderHandoverPreview>>(`/sales/orders/${orderId}/handover/async-retry`)
  },
}
