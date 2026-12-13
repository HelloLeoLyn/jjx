/** 工程任务（dev-20261213-002）：类型、状态与字段以后端返回为准。 */
export type WorkItemType = 'SPEC_PREP' | 'DRAWING'
export type WorkItemStatus = 'PENDING' | 'DONE' | 'INVALID'
export type WorkItemDemandStatus = 'PENDING' | 'CLOSED'

export interface WorkItemDemandVO {
  id: number
  orderId: number
  orderNo: string
  orderItemId: number
  productCode: string
  productName: string
  confirmationRecordId: number | null
  specVersionId: number | null
  specVersionNo: string | null
  customerVersion: string
  changeDescription: string
  expectDate: string | null
  status: WorkItemDemandStatus
  reassessResult: string | null
  closeReason: string | null
  createTime: string
}

export interface WorkItemVO {
  id: number
  type: WorkItemType
  status: WorkItemStatus
  productId: number
  productCode: string
  productName: string
  orderId: number | null
  orderNo: string | null
  orderItemId: number | null
  groupKey: string | null
  assigneeId: number | null
  assigneeName: string | null
  priority: string
  expectDate: string | null
  specVersionId: number | null
  specVersionNo: string | null
  attachmentId: number | null
  urgeCount: number
  lastUrgeTime: string | null
  closeReason: string | null
  reopenFromId: number | null
  completeBy: string | null
  completeTime: string | null
  createBy: string
  createTime: string
  overdue: boolean
  demandCount: number
  demands: WorkItemDemandVO[] | null
}

export interface WorkItemPageQuery {
  status?: string
  type?: string
  keyword?: string
  orderId?: number
  assigneeId?: number
  overdue?: boolean
  pageNum: number
  pageSize: number
}
