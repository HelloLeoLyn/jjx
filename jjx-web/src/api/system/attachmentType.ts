import request from '@/utils/request'
import type { R } from '@/types'

/** 附件类型树节点：一级分类 parentCode 为空，二级类型带 sources/hidden。 */
export interface AttachmentTypeNode {
  typeId: number
  code: string
  name: string
  parentCode?: string | null
  hidden: boolean
  isActive: number
  sortOrder: number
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
