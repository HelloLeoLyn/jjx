import request from '@/utils/request'
import type { R } from '@/types'
import type {
  RequirementPreviewRequest,
  RequirementSummary,
  RequirementConfirmRequest,
  RequirementDetail,
  RequirementRecord,
  RequirementExecutionRequest,
  RequirementExecution,
} from '@/types/production/requirementPlan'

/** 多层净需求只读试算：服务端读库存/供给，客户端只提交需求条件。 */
export function previewRequirement(data: RequirementPreviewRequest) {
  return request.post<R<RequirementSummary>>('/production/requirement/preview', data)
}

export function confirmRequirement(data: RequirementConfirmRequest) {
  return request.post<R<RequirementDetail>>('/production/requirement/confirm', data)
}
export function listRequirements() {
  return request.get<R<RequirementRecord[]>>('/production/requirement')
}
export function getRequirement(id: number) {
  return request.get<R<RequirementDetail>>(`/production/requirement/${id}`)
}
export function cancelRequirement(id: number, reason: string) {
  return request.post<R<RequirementDetail>>(`/production/requirement/${id}/cancel`, { reason })
}
export function executeRequirement(
  id: number,
  type: 'production' | 'purchase',
  data: RequirementExecutionRequest
) {
  return request.post<R<RequirementExecution>>(`/production/requirement/${id}/${type}-orders`, data)
}

export function revalidateRequirement(id: number) {
  return request.post<R<RequirementDetail>>(`/production/requirement/${id}/revalidate`)
}
