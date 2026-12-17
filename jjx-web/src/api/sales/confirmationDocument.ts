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

/** 发送接口返回值：保留版本详情，并返回本次是首次发送/同版本重发/新版本发送。 */
export interface ConfirmationDocumentSendResult extends ConfirmationDocument {
  sendAction: string
  resend: boolean
  versionCreated: boolean
}

/** 发送/重发审计记录（后端复用 sys_oper_log）。 */
export interface ConfirmationDocumentSendRecord {
  id: number
  action: string
  versionNo: number | null
  documentId: number | null
  resend: boolean
  versionCreated: boolean
  operator: string
  operatorName: string
  sentTime: string
  changes: string[]
}

export interface ConfirmationDocumentLatestSent {
  id: number
  versionNo: number
  sentTime?: string | null
  sentBy?: string | null
}

/** 列表/弹窗共用的确认书发送状态，由后端统一判定。 */
export interface ConfirmationDocumentSendStatus {
  orderId: number
  orderStatus: number
  signed: boolean
  ready: boolean
  sendable: boolean
  contentChanged: boolean
  state: string
  latestSent: ConfirmationDocumentLatestSent | null
  sendRecords: ConfirmationDocumentSendRecord[]
}

export const confirmationDocumentApi = {
  versions(orderId: number) {
    return request.get<R<ConfirmationDocumentVersion[]>>(
      `/sales/orders/${orderId}/confirmation/documents`
    )
  },
  /** 发送状态、内容是否变化、已回签与发送/重发记录。 */
  status(orderId: number) {
    return request.get<R<ConfirmationDocumentSendStatus>>(
      `/sales/orders/${orderId}/confirmation/documents/send-status`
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
    return request.post<R<ConfirmationDocumentSendResult>>(
      `/sales/orders/${orderId}/confirmation/documents/send`
    )
  },
}