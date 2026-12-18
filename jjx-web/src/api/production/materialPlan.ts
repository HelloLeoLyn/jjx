import request from '@/utils/request'
import type { R } from '@/types'
import type { MaterialPlan, MaterialPlanRequest } from '@/types/production/materialPlan'

/** 按销售订单/生产工单测算成品、半成品、物料三层用料方案。 */
export function previewMaterialPlan(data: MaterialPlanRequest) {
  return request.post<R<MaterialPlan>>('/production/material-plan/preview', data)
}

/** 保存操作员调整后的方案；仅 reserve=true 时预占库存。 */
export function saveMaterialPlan(data: MaterialPlanRequest) {
  return request.post<R<MaterialPlan>>('/production/material-plan/save', data)
}
