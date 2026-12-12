/** 工程出图任务（dev-20261212-016）：状态、动作与字段以后端返回为准。 */
export type DrawingTaskStatus = 'PENDING' | 'DONE' | 'WITHDRAWN' | 'INVALID'

export interface DrawingTaskVO {
  id: number
  orderId: number
  orderItemId: number
  orderNo: string
  productId: number
  productCode: string
  productName: string
  specVersionId: number
  specVersionNo: string | null
  confirmationRecordId: number
  customerVersion: string
  changeDescription: string
  historyRecordId: number | null
  historyLabel: string | null
  expectDate: string | null
  status: DrawingTaskStatus
  attachmentId: number | null
  urgeCount: number
  lastUrgeTime: string | null
  closeReason: string | null
  reopenFromTaskId: number | null
  completeBy: string | null
  completeTime: string | null
  createBy: string
  createTime: string
}

export interface DrawingTaskPageQuery {
  status?: string
  keyword?: string
  /** 017 确认书工作台按订单查看工程任务 */
  orderId?: number
  pageNum: number
  pageSize: number
}
