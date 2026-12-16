import request from '@/utils/request'
import type { R } from '@/types'
import type { ConfirmationConclusion } from '@/types/sales/order'

export interface FrozenConfirmationImage {
  attachmentId: number
  fileName: string
  documentType: string
  sha256: string
  version?: string | null
}

export interface ConfirmationDocumentItem {
  itemId: number
  productId: number | null
  productCode: string
  productName: string
  specification: string
  customerMaterialNo: string
  customerVersion: string
  changeDescription: string
  specVersionId: number
  specVersionNo: string
  quantity: number
  unit: string
  unitPrice: number
  amount: number
  confirmationRecordId: number
  conclusion: ConfirmationConclusion
  historyRecordId: number | null
  engineeringFingerprint: string
  /** 旧流程/历史基准的确认图；新流程以 confirmationImages 为准。 */
  image?: { attachmentId: number; sha256: string; version: string; orderItemId: number }
  confirmationSourceVersionId?: number | null
  confirmationSourceVersionNo?: string | null
  confirmationSourceStatus?: string | null
  /** 发送时冻结的作业规范确认图（附件/版本/哈希）。 */
  confirmationImages?: FrozenConfirmationImage[]
}

export interface ConfirmationDocument {
  id: number
  orderId: number
  versionNo: number
  sha256: string
  createBy: string
  createTime: string
  /** 发送时间（空=旧流程已生成但未发送）。 */
  sentTime?: string | null
  /** 发送人。 */
  sentBy?: string | null
  snapshot: {
    schema: number
    company: { name: string; address: string; phone: string; email: string; logo: string }
    order: Record<string, unknown>
    items: ConfirmationDocumentItem[]
  }
}

export interface ConfirmationDocumentVersion {
  id: number
  orderId: number
  versionNo: number
  sha256: string
  createBy: string
  createTime: string
  /** 发送时间（空=未发送）；最新已发送版本取版本号最大且发送时间非空者。 */
  sentTime?: string | null
  /** 发送人。 */
  sentBy?: string | null
}

export const confirmationDocumentApi = {
  versions(orderId: number) {
    return request.get<R<ConfirmationDocumentVersion[]>>(
      `/sales/orders/${orderId}/confirmation/documents`
    )
  },
  detail(orderId: number, documentId: number) {
    return request.get<R<ConfirmationDocument>>(
      `/sales/orders/${orderId}/confirmation/documents/${documentId}`
    )
  },
  /** 旧流程单独生成版本（保留接口兼容，不作为新流程入口）。 */
  generate(orderId: number) {
    return request.post<R<ConfirmationDocument>>(
      `/sales/orders/${orderId}/confirmation/documents`
    )
  },
  /** 发送确认书：一次生成冻结版本并记录发送时间/发送人；内容未变时后端幂等返回最新已发送版本。 */
  send(orderId: number) {
    return request.post<R<ConfirmationDocument>>(
      `/sales/orders/${orderId}/confirmation/documents/send`
    )
  },
}
