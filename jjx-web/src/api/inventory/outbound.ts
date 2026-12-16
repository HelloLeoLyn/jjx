import request from '@/utils/request'
import type { PageResult, R } from '@/types'
import type {
  PickAllocationView,
  OutboundQueryParams,
  OutboundVO,
  OutboundCreateParams,
  OutboundUpdateParams,
  OutboundStatusUpdateParams,
  OutboundApproveParams,
  OutboundRejectParams,
  OutboundDashboardData,
  PickPreviewRow,
  PickRemainingRow,
  PickItemPayload,
  PickOrderPrintVO,
  SamplePickPreviewRow,
  SamplePickItemPayload,
  SamplePickStatus,
  ProductPickRow,
} from '@/types/inventory/outbound'

// 出库管理API
export const outboundApi = {
  // 分页查询出库单列表
  list(params: OutboundQueryParams, scope?: string) {
    return request.get<R<PageResult<OutboundVO>>>('/inventory/outbound/list', {
      params: { ...params, ...(scope ? { scope } : {}) },
    })
  },

  // 获取出库单详情
  getById(outboundId: string, scope?: string) {
    return request.get<R<OutboundVO>>(`/inventory/outbound/${outboundId}`, {
      params: scope ? { scope } : undefined,
    })
  },

  getPickPrint(outboundId: string) {
    return request.get<R<PickOrderPrintVO>>(`/inventory/outbound/${outboundId}/pick-print`)
  },

  // 打样领料预览（样品BOM展开+匹配物料+可用量；dev-20260929-023）
  samplePickPreview(sampleOrderId: number) {
    return request.get<R<SamplePickPreviewRow[]>>(
      `/inventory/outbound/sample-pick/preview/${sampleOrderId}`
    )
  },

  // 打样领料（从样品单创建）
  createSamplePick(sampleOrderId: number, items: SamplePickItemPayload[]) {
    return request.post<R<number>>(`/inventory/outbound/sample-pick/${sampleOrderId}`, items)
  },

  // 打样备料状态（未备料/备料中/齐套；按打样出库单派生，dev-20261110-003）
  samplePickStatus(sampleOrderId: number) {
    return request.get<R<SamplePickStatus>>(
      `/inventory/outbound/sample-pick/status/${sampleOrderId}`
    )
  },

  // 某产品关联的领料记录（打样领料 + 生产领料；作业规范页只读，dev-20261011-026）
  listPickByProduct(productId: number) {
    return request.get<R<ProductPickRow[]>>(`/inventory/outbound/by-product/${productId}`)
  },

  // 创建出库单
  create(data: OutboundCreateParams, scope?: string) {
    return request.post<R<{ outboundId: string }>>('/inventory/outbound/create', data, {
      params: scope ? { scope } : undefined,
    })
  },

  // 更新出库单
  update(data: OutboundUpdateParams, scope?: string) {
    return request.put<R<boolean>>('/inventory/outbound/update', data, {
      params: scope ? { scope } : undefined,
    })
  },

  /** 生产领料按 FIFO 分配库位/批次（幂等） */
  allocate(outboundId: string) {
    return request.post<R<{ allocatedLines: number; shortageLines: number }>>(
      `/inventory/outbound/${outboundId}/allocate`
    )
  },

  getAllocation(outboundId: string) {
    return request.get<R<PickAllocationView>>(`/inventory/outbound/${outboundId}/allocation`)
  },

  saveAllocation(
    outboundId: string,
    data: {
      expectedFingerprint: string
      lines: Array<{
        demandItemId: string | number
        stockItemId: string | number
        quantity: number
      }>
    }
  ) {
    return request.put<R<PickAllocationView>>(`/inventory/outbound/${outboundId}/allocation`, data)
  },

  reviewMixedBatch(
    outboundId: string,
    data: { expectedFingerprint: string; approved: boolean; reason: string }
  ) {
    return request.post<R<PickAllocationView>>(
      `/inventory/outbound/${outboundId}/mixed-batch-review`,
      data
    )
  },

  // 确认出库
  confirm(outboundId: string, operatorId: string, operatorName: string, scope?: string) {
    return request.post<R<boolean>>(`/inventory/outbound/confirm/${outboundId}`, null, {
      params: { operatorId, operatorName, ...(scope ? { scope } : {}) },
    })
  },

  // 取消出库单
  cancel(outboundId: string, reason: string, scope?: string) {
    return request.post<R<boolean>>(`/inventory/outbound/cancel/${outboundId}`, null, {
      params: { reason, ...(scope ? { scope } : {}) },
    })
  },

  // 提交审批
  submitApprove(outboundId: string) {
    return request.post<R<boolean>>(`/inventory/outbound/submit-approve/${outboundId}`)
  },

  // 审批通过
  approve(data: OutboundApproveParams) {
    return request.post<R<boolean>>(`/inventory/outbound/approve/${data.outboundId}`, null, {
      params: {
        approverId: data.approverId,
        approverName: data.approverName,
        remark: data.remark,
      },
    })
  },

  // 审批驳回
  reject(data: OutboundRejectParams) {
    return request.post<R<boolean>>(`/inventory/outbound/reject/${data.outboundId}`, null, {
      params: {
        approverId: data.approverId,
        approverName: data.approverName,
        remark: data.remark,
      },
    })
  },

  // 从销售订单创建出库单
  createFromSales(salesOrderId: string) {
    return request.post<R<{ outboundId: string }>>(
      `/inventory/outbound/create-from-sales/${salesOrderId}`
    )
  },

  // 从生产工单创建出库单
  createFromProduction(workOrderId: string) {
    return request.post<R<{ outboundId: string }>>(
      `/inventory/outbound/create-from-production/${workOrderId}`
    )
  },

  // 生产领料预览（BOM展开+可用量+替代料）
  pickPreview(workOrderId: number) {
    return request.get<R<PickPreviewRow[]>>(`/inventory/outbound/pick-preview/${workOrderId}`)
  },

  // 工单剩余可领料量
  pickRemaining(workOrderId: number) {
    return request.get<R<PickRemainingRow[]>>(`/inventory/outbound/pick-remaining/${workOrderId}`)
  },

  // 追加领料（多次领料）
  createProductionPick(workOrderId: number, items: PickItemPayload[]) {
    return request.post<R<{ outboundId: string }>>(
      `/inventory/outbound/create-production-pick/${workOrderId}`,
      items
    )
  },

  createReworkSupplement(workOrderId: number, ncrId: number, items: PickItemPayload[]) {
    return request.post<R<number>>(
      `/inventory/outbound/create-rework-supplement/${workOrderId}/${ncrId}`,
      items
    )
  },

  // 查询待审批的出库单
  getPendingApproval() {
    return request.get<R<OutboundVO[]>>('/inventory/outbound/pending-approval')
  },

  // 查询日期范围内的出库单
  getByDateRange(startDate: string, endDate: string) {
    return request.get<R<OutboundVO[]>>('/inventory/outbound/date-range', {
      params: { startDate, endDate },
    })
  },

  // 根据来源单据查询出库单
  getBySource(sourceType: string, sourceId: string) {
    return request.get<R<OutboundVO>>('/inventory/outbound/source', {
      params: { sourceType, sourceId },
    })
  },

  // 更新出库单状态
  updateStatus(data: OutboundStatusUpdateParams, scope?: string) {
    return request.post<R<boolean>>(`/inventory/outbound/update-status/${data.outboundId}`, null, {
      params: { status: data.status, ...(scope ? { scope } : {}) },
    })
  },

  // 获取出库仪表板数据
  getDashboard() {
    return request.get<R<OutboundDashboardData>>('/inventory/outbound/dashboard')
  },

  // 导出出库单
  export(params: OutboundQueryParams) {
    return request.get('/inventory/outbound/export', {
      params,
      responseType: 'blob',
    })
  },
}
