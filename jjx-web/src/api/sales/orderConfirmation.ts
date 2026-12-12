import request from '@/utils/request'
import type { R } from '@/types'
import type {
  OrderConfirmationDecisionDTO,
  OrderConfirmationHistoryPage,
  OrderConfirmationRecordVO,
  OrderConfirmationSubmitCheckVO,
  OrderConfirmationSummaryVO,
} from '@/types/sales/order'

/**
 * 订单确认子流程（dev-20261212-015）。
 * 建议、历史与正式结论都由后端判定；前端只做展示和录入，不能自行推断结论。
 */
export const orderConfirmationApi = {
  /** 订单确认汇总（逐明细建议 + 当前结论 + 子流程状态） */
  summary(orderId: number) {
    return request.get<R<OrderConfirmationSummaryVO>>(`/sales/orders/${orderId}/confirmation`)
  },

  /** 提交审核前逐明细建议与阻断项 */
  submitCheck(orderId: number) {
    return request.get<R<OrderConfirmationSubmitCheckVO>>(
      `/sales/orders/${orderId}/confirmation/submit-check`
    )
  },

  /** 历史确认基准分页 */
  history(orderId: number, itemId: number, pageNum = 1, pageSize = 20) {
    return request.get<R<OrderConfirmationHistoryPage>>(
      `/sales/orders/${orderId}/confirmation/items/${itemId}/history`,
      { params: { pageNum, pageSize } }
    )
  },

  /** 正式结论：沿用历史 / 新出图 / 无需确认 */
  decide(orderId: number, itemId: number, data: OrderConfirmationDecisionDTO) {
    return request.post<R<OrderConfirmationRecordVO>>(
      `/sales/orders/${orderId}/confirmation/items/${itemId}/decisions`,
      data
    )
  },

  /** 无需确认的独立特批（sales:order:confirmation:waive） */
  approveWaiver(orderId: number, itemId: number, expectedRecordId: number, reason: string) {
    return request.post<R<OrderConfirmationRecordVO>>(
      `/sales/orders/${orderId}/confirmation/items/${itemId}/waiver-approval`,
      { expectedRecordId, reason }
    )
  },
}
