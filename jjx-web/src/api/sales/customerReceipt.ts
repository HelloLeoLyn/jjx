import request from '@/utils/request'
import type { R } from '@/types'

export interface CustomerReceipt {
  id: number
  orderId: number
  documentId: number
  versionNo: number
  confirmMethod: string
  confirmedBy: string
  confirmedAt: string
  remark: string
  attachmentId: number
  attachmentSha256: string
  createBy: string
  createTime: string
}

export interface ConfirmCustomerReceipt {
  documentId: number
  confirmMethod: string
  confirmedBy: string
  confirmedAt: string
  remark: string
  attachmentId: number
}

export const customerReceiptApi = {
  list(orderId: number) {
    return request.get<R<CustomerReceipt[]>>(`/sales/orders/${orderId}/confirmation/receipts`)
  },
  confirm(orderId: number, payload: ConfirmCustomerReceipt) {
    return request.post<R<number>>(`/sales/orders/${orderId}/confirmation/receipts`, payload)
  },
}
