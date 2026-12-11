import request from '@/utils/request'
import type { R } from '@/types'

/** 附件类型树节点：一级分类 parentCode 为空，下级类型带 sources/hidden；children 支持任意层级。 */
export interface AttachmentTypeNode {
  typeId: number
  code: string
  name: string
  parentCode?: string | null
  hidden: boolean
  isActive: number
  sortOrder: number
  /** 图片大类（工程图片分组展示用） */
  categoryName?: string | null
  /** 子图类型 */
  subTypeName?: string | null
  sources: string[]
  children: AttachmentTypeNode[]
}

export interface AttachmentTypeSaveDTO {
  parentCode?: string | null
  code: string
  name: string
  sortOrder?: number
  isActive?: number
  hidden?: boolean
  sources?: string[]
}

/** 公共附件类型维护（一级分类 + 二级类型），唯一真源是后端 sys_attachment_type 树。 */
export const attachmentTypeApi = {
  tree() {
    return request.get<R<AttachmentTypeNode[]>>('/system/attachment-type/tree')
  },
  /** 可选来源白名单（后端 AttachmentSourcePolicy） */
  sources() {
    return request.get<R<string[]>>('/system/attachment-type/sources')
  },
  create(data: AttachmentTypeSaveDTO) {
    return request.post<R<number>>('/system/attachment-type', data)
  },
  update(typeId: number, data: AttachmentTypeSaveDTO) {
    return request.put<R<void>>(`/system/attachment-type/${typeId}`, data)
  },
  changeStatus(typeId: number, isActive: number) {
    return request.put<R<void>>(`/system/attachment-type/${typeId}/status`, null, { params: { isActive } })
  },
  remove(typeId: number) {
    return request.delete<R<void>>(`/system/attachment-type/${typeId}`)
  },
}
