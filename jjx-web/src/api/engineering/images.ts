import request from '@/utils/request'

export interface EngineeringImage {
  attachmentId: number
  name: string
  documentType: string
  documentTypeLabel: string
  sourceType: string
  sourceLabel: string
  assocNo: string
  fileSize: number
  width: number | null
  height: number | null
  fileType: string
  image: boolean
  createdAt: string
}

export interface EngineeringImagePage {
  productId: number
  productCode: string
  machineModel: string
  types: { value: string; label: string; hidden?: boolean }[]
  total: number
  pageNum: number
  pageSize: number
  rows: EngineeringImage[]
}

export const engineeringImageApi = {
  list: (params: {
    productId: number
    documentType?: string
    source?: string
    keyword?: string
    pageNum?: number
    pageSize?: number
  }) => request.get('/engineering/images', { params }),
  updateType: (productId: number, attachmentId: number, documentType: string) =>
    request.put(`/engineering/images/${productId}/attachments/${attachmentId}/type`, { documentType }),
  append: (productId: number, items: { attachmentId: number; documentType: string }[]) =>
    request.post(`/engineering/images/${productId}/attachments`, { items }),
}
