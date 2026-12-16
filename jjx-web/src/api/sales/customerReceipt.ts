import request from '@/utils/request'
import type { R } from '@/types'

export interface ConfirmationImageFile {
  attachmentId: number
  fileName: string
  documentType: string
  sha256: string
}

export interface OrderConfirmationImageLine {
  itemId: number
  productId: number | null
  productCode: string
  productName: string
  versionId: number | null
  versionNo: string | null
  /** 来源作业规范行状态（DRAFT/PENDING/PUBLISHED 等）。 */
  versionStatus?: string | null
  files: ConfirmationImageFile[]
}

export interface CustomerReceipt {
  id: number
  orderId: number
  documentId: number | null
  versionNo: number | null
  confirmMethod: string
  confirmedBy: string
  confirmedAt: string
  remark: string
  attachmentId: number
  attachmentSha256: string
  /** 确认时各明细/产品作业规范版本快照（JSON 字符串）。 */
  confirmedSpecVersions?: string | null
  createBy: string
  createTime: string
}

export interface ConfirmCustomerReceipt {
  /** 必须对应订单最新已发送的确认书版本。 */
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
  /** 订单明细确认图：取作业规范草稿/已发布版本的 ENG_CFM 附件。 */
  images(orderId: number) {
    return request.get<R<OrderConfirmationImageLine[]>>(`/sales/orders/${orderId}/confirmation/images`)
  },
  confirm(orderId: number, payload: ConfirmCustomerReceipt) {
    return request.post<R<number>>(`/sales/orders/${orderId}/confirmation/receipts`, payload)
  },
}
