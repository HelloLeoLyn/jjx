/** 审核后处理异步事件（dev-20261215-003）。 */
export interface OrderAsyncEvent {
  id: number
  eventCode: string
  eventName: string
  status: number
  statusLabel: string
  retryCount: number | null
  maxRetry: number | null
  lastError: string | null
  failed: boolean
  createTime: string | null
  finishedTime: string | null
}

/** 订单交接确认（dev-20261213-003）。 */
export interface OrderHandoverItem {
  itemId: number
  productId: number | null
  productCode: string
  productName: string
  quantity: number | null
  unitPrice: number | null
  customerVersion: string
  specVersionId: number | null
  specVersionNo: string | null
  specStatus: 'AVAILABLE' | 'NEED_PREP' | 'NEED_CHANGE'
  specStatusLabel: string
  needSample: number
  sampleSuggestion: number
  groupKey: string | null
  assigneeId: number | null
  assigneeName: string | null
  engineerId: number | null
  engineerName: string | null
  expectDate: string | null
}

export interface HandoverEngineer {
  userId: number
  userName: string
  name: string
  groupName: string
}

export interface OrderHandoverPreview {
  order: {
    orderId: number
    orderNo: string
    customerId: number | null
    customerName: string | null
    deliveryDate: string | null
    orderStatus: number
    handoverNote: string | null
    sampleCreateError: string | null
    workItemDispatchError: string | null
  }
  items: OrderHandoverItem[]
  errors: string[]
  summary: { specCount: number; sampleCount: number; failedCount: number }
  asyncEvents?: OrderAsyncEvent[]
}
