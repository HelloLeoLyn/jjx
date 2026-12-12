import request from '@/utils/request'
import type { R, PageResult } from '@/types'
import type { DrawingTaskPageQuery, DrawingTaskVO } from '@/types/sales/drawingTask'

/**
 * 工程出图任务（dev-20261212-016）。
 * 上传工厂确认图仍走通用附件接口（bizType=order_confirmation_item, bizId=订单明细ID），
 * 完成动作由后端校验任务/明细/图片归属与工程基准。
 */
export const drawingTaskApi = {
  page(params: DrawingTaskPageQuery) {
    return request.get<R<PageResult<DrawingTaskVO>>>('/sales/orders/drawing-tasks', { params })
  },

  detail(taskId: number) {
    return request.get<R<DrawingTaskVO>>(`/sales/orders/drawing-tasks/${taskId}`)
  },

  urge(taskId: number) {
    return request.post<R<DrawingTaskVO>>(`/sales/orders/drawing-tasks/${taskId}/urge`)
  },

  withdraw(taskId: number, reason: string) {
    return request.post<R<DrawingTaskVO>>(`/sales/orders/drawing-tasks/${taskId}/withdraw`, { reason })
  },

  complete(taskId: number, attachmentId: number) {
    return request.post<R<DrawingTaskVO>>(`/sales/orders/drawing-tasks/${taskId}/complete`, { attachmentId })
  },

  reopen(taskId: number) {
    return request.post<R<DrawingTaskVO>>(`/sales/orders/drawing-tasks/${taskId}/reopen`)
  },

  initiate(orderId: number, itemId: number) {
    return request.post<R<DrawingTaskVO>>(
      `/sales/orders/${orderId}/confirmation/items/${itemId}/drawing-task`
    )
  },
}
