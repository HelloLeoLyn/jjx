import request from '@/utils/request'
import type { R } from '@/types'
import type { ChangeContext, ChangeRowPayload } from '@/views/engineering/change-request/types'

/**
 * 变更需求接口（dev-20261207-021）
 * 单头复用 biz_requirement，明细落 biz_requirement_item。
 */
export interface ChangeRequestSavePayload {
  orderId: number
  title?: string
  cutoverMode?: string
  remark?: string
  rows: ChangeRowPayload[]
}

export const changeRequestApi = {
  /** 带出现行工程资料：样品单 + 客供资料 + BOM/路线/菲林/图纸/规范 */
  context(orderId: number) {
    return request.get<R<ChangeContext>>(`/biz/requirement/change-request/context/${orderId}`)
  },
  page(params: Record<string, unknown>) {
    return request.get<R<Record<string, unknown>>>('/biz/requirement/change-request/page', { params })
  },
  detail(requirementId: number) {
    return request.get<R<Record<string, unknown>>>(`/biz/requirement/change-request/${requirementId}`)
  },
  create(payload: ChangeRequestSavePayload) {
    return request.post<R<number>>('/biz/requirement/change-request', payload)
  },
  update(requirementId: number, payload: ChangeRequestSavePayload) {
    return request.put<R<void>>(`/biz/requirement/change-request/${requirementId}`, payload)
  },
  submit(requirementId: number) {
    return request.post<R<void>>(`/biz/requirement/change-request/${requirementId}/submit`)
  },
}
