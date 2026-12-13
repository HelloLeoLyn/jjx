import request from '@/utils/request'
import type { R } from '@/types'
import type { ConfirmationConclusion } from '@/types/sales/order'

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
  image?: { attachmentId: number; sha256: string; version: string; orderItemId: number }
}

export interface ConfirmationDocument {
  id: number
  orderId: number
  versionNo: number
  sha256: string
  createBy: string
  createTime: string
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
  generate(orderId: number) {
    return request.post<R<ConfirmationDocument>>(
      `/sales/orders/${orderId}/confirmation/documents`
    )
  },
}
