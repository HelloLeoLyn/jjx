import request from '@/utils/request'
import type { R } from '@/types'
import type { PlanVersionIssue } from '@/api/sales/orderStatus'

export interface PlanCheckItem {
  code: string
  label: string
  passed: boolean
  requiresConfirmation?: boolean
  message: string
}

export interface PendingPlanOrder {
  orderId: number
  orderNo: string
  customerName?: string | null
  orderStatus?: number | null
  deliveryDate?: string | null
  totalQuantity?: number | null
  finalAmount?: number | string | null
  createTime?: string | null
  confirmedAt?: string | null
}

export interface PlanPendingPage {
  records: PendingPlanOrder[]
  total: number
  current?: number
  size?: number
  pages?: number
}

export interface PlanPrecheck {
  orderId: number
  orderNo: string
  customerName?: string | null
  deliveryDate?: string | null
  totalQuantity?: number | null
  blocked: boolean
  requiresConfirmation: boolean
  hardChecks: PlanCheckItem[]
  warnings: PlanCheckItem[]
  issues: PlanVersionIssue[]
  kitPreview?: Record<string, any> | null
  stockPreview?: Record<string, any> | null
  materialPreview?: Record<string, any> | null
  semiPreview?: Record<string, any> | null
}

export interface PlanGenerateResult {
  orderId: number
  orderNo?: string
  planCount: number
  kitStatus?: string
  kitShortageCount?: number | null
  kitCheckError?: string | null
  stockReserveStatus?: string
  stockReserveError?: string | null
  materialReserveStatus?: string
  materialReserveError?: string | null
  resourceAttemptTime?: string | null
}

export interface PlanResourceDetail {
  salesOrderId: number
  salesOrderNo?: string
  kitStatus?: string
  kitShortageCount?: number | null
  kitCheckError?: string | null
  stockReserveStatus?: string
  stockReserveError?: string | null
  stockReserveItems?: Record<string, any>[]
  materialReserveStatus?: string
  materialReserveError?: string | null
  materialReserveItems?: Record<string, any>[]
  resourceAttemptTime?: string | null
  shortagePreview?: Record<string, any> | null
}

export function getPendingPlanOrders(params: { pageNum: number; pageSize: number }) {
  return request.get<R<PlanPendingPage>>('/production/order/plan/pending', { params })
}

export function getPlanPrecheck(salesOrderId: number) {
  return request.get<R<PlanPrecheck>>(`/production/order/plan/${salesOrderId}/precheck`)
}

export function generateProductionPlan(salesOrderId: number, confirmVersion = false) {
  return request.post<R<PlanGenerateResult>>(
    `/production/order/plan/${salesOrderId}/generate`,
    confirmVersion ? { confirmVersion: true } : undefined
  )
}

export function retryPlanCheck(salesOrderId: number) {
  return request.post<R<PlanResourceDetail>>(`/production/order/plan/${salesOrderId}/retry-check`)
}

export function retryPlanResources(salesOrderId: number) {
  return request.post<R<PlanResourceDetail>>(`/production/order/plan/${salesOrderId}/retry-resource`)
}

export function getPlanResourceDetail(salesOrderId: number) {
  return request.get<R<PlanResourceDetail>>(`/production/order/plan/${salesOrderId}/resource`)
}
