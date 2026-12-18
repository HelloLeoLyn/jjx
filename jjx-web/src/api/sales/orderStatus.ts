import request from '@/utils/request'
import type { PageResult, R } from '@/types'
import type { SalesDeliveryCreateDTO } from '@/api/sales/delivery'
import type { PlanConvertInkRow } from '@/types/production/order'

export interface PlanVersionIssue {
  kind: string
  itemId?: number | null
  productId?: number | null
  productCode?: string
  productName?: string
  latestVersionId?: number | null
  latestVersionNo?: string | null
  confirmedVersionId?: number | null
  confirmedVersionNo?: string | null
  unpublishedVersionId?: number | null
  unpublishedVersionNo?: string | null
  unpublishedStatus?: string | null
  message: string
}

export interface PlanVersionCheck {
  requiresConfirmation: boolean
  blocked: boolean
  issues: PlanVersionIssue[]
}

export interface ProductionSubmitCheckItem {
  code: string
  label: string
  passed: boolean
  requiresConfirmation?: boolean
  message: string
}

export interface ProductionSubmitPrecheck {
  orderId: number
  orderNo: string
  customerName?: string | null
  deliveryDate?: string | null
  totalQuantity?: number | null
  blocked: boolean
  requiresConfirmation: boolean
  submitted: boolean
  submittedTime?: string | null
  submittedBy?: string | null
  blockers: ProductionSubmitCheckItem[]
  warnings: ProductionSubmitCheckItem[]
  issues: PlanVersionIssue[]
  unverifiedCodes?: string[]
  resourcesVerified?: boolean
  resourceChecks?: {
    resourceType: string
    resourceName: string
    processName?: string
    gap: number
    reason?: string
    coveredByScreen?: boolean
    productCode?: string
    productName?: string
  }[]
  resourceWarnings?: string[]
  ink?: { verified: boolean; required?: boolean; message?: string; rows: PlanConvertInkRow[] }
  kitPreview?: Record<string, any> | null
  stockPreview?: Record<string, any> | null
  materialPreview?: Record<string, any> | null
  semiPreview?: Record<string, any> | null
}

export interface ProductionSubmitResult {
  orderId: number
  orderNo?: string
  planCount: number
  planIds?: number[]
  alreadySubmitted?: boolean
  submittedBy?: string | null
  submittedTime?: string | null
  warnings?: ProductionSubmitCheckItem[]
  issues?: PlanVersionIssue[]
}
// 添加以下 API 方法
export const orderStatusApi = {
  // ==================== 订单状态流转 ====================
  /** 提交审核 */
  submitOrderReview(orderId: number) {
    return request.put<R<void>>(`/sales/orders/${orderId}/status/submissions`)
  },

  /** 审核通过，记录本次已绑定的订单附件引用 */
  approveOrder(orderId: number, remark: string, attachmentRefIds?: number[]) {
    return request.put<R<void>>(`/sales/orders/${orderId}/status/approval`, { orderId, remark, attachmentRefIds })
  },

  /** 审核驳回 */
  rejectOrder(orderId: number, remark: string, attachmentRefIds?: number[]) {
    return request.put<R<void>>(`/sales/orders/${orderId}/status/rejection`, { orderId, remark, attachmentRefIds })
  },


  // 开始审核
  startReview: (orderId: number) => request.put(`/sales/orders/${orderId}/status/review`),

  // 取消审核
  cancelReview: (orderId: number) => request.delete(`/sales/orders/${orderId}/status/review`),

  // 重新提交
  resubmit: (orderId: number) => request.put(`/sales/orders/${orderId}/status/resubmissions`),

  // 发送客户确认
  sendToCustomer: (orderId: number, context?: string) =>
    request.put(`/sales/orders/${orderId}/status/send-to-customer`, {
      orderId,
      context: context || '',
    }),

  // 生成生产计划前检查：更新未发布版本 / 客户回签版本一致性
  planVersionCheck: (orderId: number) =>
    request.get<R<PlanVersionCheck>>(`/sales/orders/${orderId}/status/generate-plan/precheck`),

  // 提交生产前检查（dev-20261217-021）：客户回签是入口前提，资源只提醒
  precheckSubmitProduction: (orderId: number) =>
    request.get<R<ProductionSubmitPrecheck>>(`/sales/orders/${orderId}/production-submit/precheck`),

  // 提交生产并自动生成计划（不预占、不固定最终数量）；confirmVersion=true 为二次确认按最新已发布版本排产
  submitProduction: (orderId: number, confirmVersion = false) =>
    request.post<R<ProductionSubmitResult>>(
      `/sales/orders/${orderId}/production-submit`,
      confirmVersion ? { confirmVersion: true } : undefined,
    ),

  // 发货（7→8，触发 order.delivering 自动创建销售出库单扣库存，2026-08-12）
  shipOrder: (orderId: number, body?: SalesDeliveryCreateDTO) =>
    request.put(`/sales/orders/${orderId}/status/ship`, body),

  // 完成订单
  completeOrder: (orderId: number) => request.put(`/sales/orders/${orderId}/status/complete`),

  // 取消订单
  cancelOrder: (orderId: number, reason: string) =>
    request.delete(`/sales/orders/${orderId}/status`, { data: { reason } }),
}
