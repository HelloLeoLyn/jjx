import request from '@/utils/request'
import type { R, PageResult } from '@/types'
import type { WorkItemPageQuery, WorkItemVO } from '@/types/engineering/workItem'

/** 工程任务（dev-20261213-002）。 */
export const workItemApi = {
  page(params: WorkItemPageQuery) {
    return request.get<R<PageResult<WorkItemVO>>>('/engineering/work-items', { params })
  },
  detail(id: number) {
    return request.get<R<WorkItemVO>>(`/engineering/work-items/${id}`)
  },
  complete(id: number, attachmentId?: number) {
    return request.post<R<WorkItemVO>>(`/engineering/work-items/${id}/complete`, attachmentId ? { attachmentId } : {})
  },
  urge(id: number) {
    return request.post<R<WorkItemVO>>(`/engineering/work-items/${id}/urge`)
  },
  reassign(id: number, assigneeId: number, assigneeName?: string) {
    return request.post<R<WorkItemVO>>(`/engineering/work-items/${id}/reassign`, { assigneeId, assigneeName })
  },
  withdraw(id: number, reason: string) {
    return request.post<R<WorkItemVO>>(`/engineering/work-items/${id}/withdraw`, { reason })
  },
  reopen(id: number) {
    return request.post<R<WorkItemVO>>(`/engineering/work-items/${id}/reopen`)
  },
  initiate(orderId: number, itemId: number) {
    return request.post<R<WorkItemVO>>(`/engineering/work-items/orders/${orderId}/items/${itemId}`)
  },
}
