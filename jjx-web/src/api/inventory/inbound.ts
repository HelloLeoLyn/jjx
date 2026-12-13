import request from '@/utils/request'
import type { R, PageResult } from '@/types'
import type {
  InboundQueryParams,
  InboundVO,
  InboundCreateParams,
  InboundUpdateParams,
  InboundStatusUpdateParams,
  InboundApproveParams,
  InboundRejectParams,
  InboundDashboardData,
  InboundInspectionSubmitParams,
  IqcPendingVO,
} from '@/types/inventory/inbound'

export interface SampleReturnPreviewRow {
  returnKey: string
  inventoryItemId: string | number
  materialId: string | number
  materialCode: string
  materialName: string
  specification?: string
  unit?: string
  batchNo: string
  warehouseId: string | number
  locationId?: string | number
  issuedQty: number
  returnedQty: number
  returnableQty: number
}

// 入库管理API
export const inboundApi = {
  /**
   * 半成品入库（dev-20261213-025）：工单 + 项目集合 → 待确认入库单，仓库确认选库位后过账。
   * 数量不校验工单累计合格上限（已定口径）。
   */
  createSemiFromProduction(data: {
    orderId: string | number
    processIds: number[]
    quantity: number
    remark?: string
  }) {
    return request.post<R<string | number>>('/inventory/inbound/semi', data)
  },
  saveRollPlan(itemId: string, rolls: import('@/types/inventory/inbound').RollReceiptEntry[]) {
    // 面积不作为输入；服务端从原始尺寸重算，并核对原明细允收量。
    return request.post<R<boolean>>(`/inventory/inbound/roll-plan/${itemId}`, {
      rolls: rolls.map(({ rollNo, widthMm, lengthM }) => ({ rollNo, widthMm, lengthM })),
    })
  },
  sampleReturnPreview(sampleOrderId: string | number) {
    return request.get<R<SampleReturnPreviewRow[]>>(
      `/inventory/inbound/sample-return-preview/${sampleOrderId}`
    )
  },

  sampleReturn(
    sampleOrderId: string | number,
    items: { returnKey: string; quantity: number }[],
    reason?: string
  ) {
    return request.post<R<string | number>>('/inventory/inbound/sample-return', items, {
      params: { sampleOrderId, reason },
    })
  },

  // IQC 采购收货单及检验进度（分页）
  iqcList(params: {
    pageNum: number
    pageSize: number
    inboundNo?: string
    orderStatus?: number
    fillInspection?: boolean
  }) {
    return request.get<R<PageResult<IqcPendingVO>>>('/inventory/inbound/iqc-list', { params })
  },

  // 分页查询入库单列表
  /**
   * 返工退料预览（dev-20260923-043）：该不良单的补料明细 / 已退 / 可退（净耗口径），含原发料批次
   */
  returnPreview(ncrId: number) {
    return request.get<R<Record<string, any>[]>>(`/inventory/inbound/return-preview/${ncrId}`)
  },
  /**
   * 返工退料入库（dev-20260923-043）：单号 RTN-工单-NCR-序号；批次回原发料批次；自动审批+过账
   */
  productionReturn(orderId: number, ncrId: number, reason: string, items: Record<string, any>[]) {
    return request.post<R<number>>('/inventory/inbound/production-return', items, {
      params: { orderId, ncrId, reason },
    })
  },
  list(params: InboundQueryParams) {
    return request.get<R<PageResult<InboundVO>>>('/inventory/inbound/list', {
      params,
    })
  },

  // 获取入库单详情
  getById(inboundId: string) {
    return request.get<R<InboundVO>>(`/inventory/inbound/${inboundId}`)
  },
  getIqcWorkbench(inboundId: string) {
    return request.get<R<any>>(`/inventory/inbound/iqc-workbench/${inboundId}`)
  },

  // 创建入库单
  create(data: InboundCreateParams) {
    return request.post<R<{ inboundId: string }>>('/inventory/inbound/create', data)
  },

  // 更新入库单
  update(data: InboundUpdateParams) {
    return request.put<R<boolean>>('/inventory/inbound/update', data)
  },

  // 确认入库
  confirm(
    inboundId: string,
    operatorId: string,
    operatorName: string,
    data?: {
      locationId?: number
      /** slotNo：格内序号 1-99（dev-20261213-017），空=不编号 */
      items?: Array<{ itemId: number; locationId: number; slotNo?: number }>
    }
  ) {
    return request.post<R<boolean>>(`/inventory/inbound/confirm/${inboundId}`, data, {
      params: { operatorId, operatorName },
    })
  },

  // 取消入库单
  cancel(inboundId: string, reason: string) {
    return request.post<R<boolean>>(`/inventory/inbound/cancel/${inboundId}`, null, {
      params: { reason },
    })
  },

  // 提交审批
  submitApprove(inboundId: string, data?: InboundInspectionSubmitParams) {
    return request.post<R<boolean>>(`/inventory/inbound/submit-approve/${inboundId}`, data)
  },

  approveInspectionItem(itemId: string, data: Omit<InboundApproveParams, 'inboundId'>) {
    return request.post<R<boolean>>(`/inventory/inbound/inspection-item/${itemId}/approve`, data)
  },

  /** 批量 IQC 审核通过：逐项执行，返回每一项的成功/失败原因（dev-20261124-007） */
  batchApproveInspectionItems(itemIds: number[], data?: { remark?: string }) {
    return request.post<R<Array<{ itemId: number; success: boolean; message?: string }>>>(
      '/inventory/inbound/iqc/batch-approve',
      { itemIds, ...data }
    )
  },

  rejectInspectionItem(itemId: string, data: Omit<InboundRejectParams, 'inboundId'>) {
    return request.post<R<boolean>>(`/inventory/inbound/inspection-item/${itemId}/reject`, data)
  },

  reinspectItem(itemId: string) {
    return request.post<R<number>>(`/inventory/inbound/inspection-item/${itemId}/reinspect`)
  },
  // 重算入库单审核状态：明细已全部审核但单据仍停在待审批时收尾（幂等）
  syncReviewStatus(inboundId: string) {
    return request.post<R<boolean>>(`/inventory/inbound/sync-review-status/${inboundId}`)
  },
  listQuarantine(inboundId: string) {
    return request.get<R<any[]>>(`/inventory/inbound/${inboundId}/iqc-quarantine`)
  },
  handleQuarantine(quarantineId: string, data: any) {
    return request.post<R<boolean>>(
      `/inventory/inbound/iqc-quarantine/${quarantineId}/action`,
      data
    )
  },
  listDispositionOrders(inboundId: string) {
    return request.get<R<any[]>>(`/inventory/inbound/${inboundId}/iqc-disposition-orders`)
  },
  pageIqcQuarantine(params: {
    pageNum: number
    pageSize: number
    pendingOnly?: boolean
    settledOnly?: boolean
    materialKeyword?: string
    batchNo?: string
    inboundNo?: string
    sourceNo?: string
    supplierName?: string
  }) {
    return request.get<
      R<{
        page: PageResult<any>
        dispositionOrders: any[]
        reworkOrders: any[]
        batches: any[]
      }>
    >('/inventory/inbound/iqc-quarantine/page', { params })
  },
  pageIqcDisposition(params: {
    pageNum: number
    pageSize: number
    materialKeyword?: string
    batchNo?: string
    inboundNo?: string
    sourceNo?: string
    supplierName?: string
  }) {
    return request.get<R<PageResult<any>>>('/inventory/inbound/iqc-disposition-orders/page', {
      params,
    })
  },
  listAllDispositionOrders(action?: string) {
    return request.get<R<any[]>>('/inventory/inbound/iqc-disposition-orders/list', {
      params: { action },
    })
  },
  getDispositionOrder(dispositionId: string) {
    return request.get<R<any>>(`/inventory/inbound/iqc-disposition-orders/${dispositionId}`)
  },
  listIqcReturnOrders(inboundId: string) {
    return request.get<R<any[]>>(`/inventory/inbound/${inboundId}/iqc-return-orders`)
  },

  // 审批通过
  approve(data: InboundApproveParams) {
    return request.post<R<boolean>>(`/inventory/inbound/approve/${data.inboundId}`, null, {
      params: {
        approverId: data.approverId,
        approverName: data.approverName,
        remark: data.remark,
      },
    })
  },

  // 审批驳回
  reject(data: InboundRejectParams) {
    return request.post<R<boolean>>(`/inventory/inbound/reject/${data.inboundId}`, null, {
      params: {
        approverId: data.approverId,
        approverName: data.approverName,
        remark: data.remark,
      },
    })
  },

  // 从采购订单创建入库单
  createFromPurchase(purchaseOrderId: string) {
    return request.post<R<{ inboundId: string }>>(
      `/inventory/inbound/create-from-purchase/${purchaseOrderId}`
    )
  },

  // 从生产工单创建入库单
  createFromProduction(workOrderId: string) {
    return request.post<R<{ inboundId: string }>>(
      `/inventory/inbound/create-from-production/${workOrderId}`
    )
  },

  // 查询待审批的入库单
  getPendingApproval() {
    return request.get<R<InboundVO[]>>('/inventory/inbound/pending-approval')
  },

  // 查询日期范围内的入库单
  getByDateRange(startDate: string, endDate: string) {
    return request.get<R<InboundVO[]>>('/inventory/inbound/date-range', {
      params: { startDate, endDate },
    })
  },

  // 根据来源单据查询入库单
  getBySource(sourceType: string, sourceId: string) {
    return request.get<R<InboundVO>>('/inventory/inbound/source', {
      params: { sourceType, sourceId },
    })
  },

  // 更新入库单状态
  updateStatus(data: InboundStatusUpdateParams) {
    return request.post<R<boolean>>(`/inventory/inbound/update-status/${data.inboundId}`, null, {
      params: { status: data.status },
    })
  },

  // 获取入库仪表板数据
  getDashboard() {
    return request.get<R<InboundDashboardData>>('/inventory/inbound/dashboard')
  },

  // 导出入库单
  export(params: InboundQueryParams) {
    return request.get('/inventory/inbound/export', {
      params,
      responseType: 'blob',
    })
  },
}
