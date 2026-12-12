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
  /** 作业规范草稿附件清单的打印标记；非作业规范来源 / 不在清单内为 null（dev-20261211-022）。 */
  print: boolean | null
  /** 刀模成对图纸以 PNG 预览为主行，原图仍可单独下载。 */
  originalAttachmentId?: number | null
  originalName?: string | null
}

export interface EngineeringImagePage {
  productId: number
  productCode: string
  machineModel: string
  types: { value: string; label: string; hidden?: boolean }[]
  imageTypes: string[]
  missingRequired: string[]
  missingOptional: string[]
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
  /**
   * 工程图片页就地改附件元数据（dev-20261211-022）：只改作业规范当前草稿清单中的该附件。
   * documentType / print 至少传一个；选中即保存。
   */
  saveAttachmentMeta: (
    productId: number,
    body: { attachmentId: number; documentType?: string; print?: boolean }
  ) => request.put(`/product/${productId}/work-spec/attachments/meta`, body),
}
