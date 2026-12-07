import type { SampleTransferPreview, SampleTransferConfirmResult } from './sampleTransfer'
import rawRequest from '@/utils/request'
import type { AxiosRequestConfig } from 'axios'
import type { PageResult, R as ApiResult } from '@/types'
import type {
  OrderSampleOptions,
  OrderBatchSampleRequest,
  CreateFromQuotationDTO,
  InkSuggestion,
  SalesOrderProduct,
  SampleBomItem,
  SampleConvertCheck,
  SampleConvertDTO,
  SampleConvertExtras,
  SampleConvertItem,
  SampleOrder,
  SampleOrderCreateDTO,
  SampleOrderListParams,
  SampleOrderQueryParams,
  SampleOrderUpdateDTO,
  SampleDefectRecord,
  SampleDefectRecordDTO,
  SampleRequisitionSign,
  SampleProcess,
  SampleProcessPlanDTO,
  SampleProcessStatusDTO,
  SampleProductPlan,
  SampleRound,
  SampleSourceInquiry,
  SampleSourceQuotation,
  SampleStatusOption,
  SampleSummary,
  SamplePickCostSummary,
  SampleTransferReminder,
  SampleTransferResult,
} from '@/types/sales/sampleOrder'

/** request 拦截器返回业务响应体；在 API 边界统一校正 Axios 的原始响应声明。 */
const request = <T>(config: AxiosRequestConfig): Promise<T> =>
  rawRequest(config) as unknown as Promise<T>

type R<T> = Omit<ApiResult<T>, 'data'> & { data: T }

/** 印刷工序历史输入联想（1225） */
export function getProcessHistory() {
  return request<R<Record<string, string[]>>>({
    url: '/sales/sample-order/process/history',
    method: 'get',
  })
}

/** 色号联想（2026-09-04：空=常用TOP10，有输入=字典模糊搜） */
export function suggestSampleColors(keyword?: string, limit?: number) {
  return request<R<string[]>>({
    url: '/sales/sample-order/process/color-suggest',
    method: 'get',
    params: { keyword, limit },
  })
}

/** 油墨联想（2026-09-04：空=常用TOP10，有输入=INK物料+历史模糊搜；返回 [{text, materialId}]） */
export function suggestSampleInks(keyword?: string, limit?: number) {
  return request<R<InkSuggestion[]>>({
    url: '/sales/sample-order/process/ink-suggest',
    method: 'get',
    params: { keyword, limit },
  })
}

export type { SampleOrderQueryParams } from '@/types/sales/sampleOrder'

// 样品单接口
export const sampleOrderApi = {
  previewConfirmedRound(orderId: number, roundId: number) {
    return request<R<SampleTransferPreview>>({ url: `/sample/transfer/preview/${orderId}`, method: 'get', params: { roundId } })
  },
  confirmArchivedScheme(data: { orderId: number; roundId: number; confirmedSchemeId: number; requestId: string; targetProductId?: number | null; materialProjects?: import('@/api/sales/sampleTransfer').MaterialProjectSelection[] }) {
    return request<R<SampleTransferConfirmResult>>({ url: '/sample/transfer/confirm', method: 'post', data })
  },
  getOrderSampleOptions(sourceOrderId: number) {
    return request<R<OrderSampleOptions>>({
      url: `/sales/sample-order/from-order/${sourceOrderId}`,
      method: 'get',
    })
  },
  createBatchFromOrder(sourceOrderId: number, data: OrderBatchSampleRequest) {
    return request<R<SampleOrder[]>>({
      url: `/sales/sample-order/from-order/${sourceOrderId}`,
      method: 'post',
      data,
    })
  },
  // 从报价单创建样品单
  // 新增样品单（直接选客户+产品明细，报价单可选）
  create(data: SampleOrderCreateDTO) {
    return request<R<SampleOrder>>({
      url: '/sales/sample-order',
      method: 'post',
      data,
    })
  },

  // 更新样品单（驳回后编辑：仅样品需求已创建状态可编辑，明细全量替换）
  update(orderId: number, data: SampleOrderUpdateDTO) {
    return request<R<SampleOrder>>({
      url: `/sales/sample-order/${orderId}`,
      method: 'put',
      data,
    })
  },

  createFromQuotation(quotationId: number, data?: CreateFromQuotationDTO) {
    return request<R<SampleOrder>>({
      url: `/sales/sample-order/create-from-quotation/${quotationId}`,
      method: 'post',
      params: data,
    })
  },

  createSplitFromQuotation(quotationId: number, data?: CreateFromQuotationDTO) {
    return request<R<SampleOrder[]>>({
      url: `/sales/sample-order/create-split-from-quotation/${quotationId}`,
      method: 'post',
      params: data,
    })
  },

  // 复制样品单（DEV-1114：仅已完成/已取消终态单，一键生成新草稿单）
  copy(orderId: number) {
    return request<R<SampleOrder>>({
      url: `/sales/sample-order/copy/${orderId}`,
      method: 'post',
    })
  },

  // 样品单列表（旧接口，兼容工作台调用）
  list(params?: SampleOrderListParams) {
    return request<R<SampleOrder[]>>({
      url: '/sales/sample-order/list',
      method: 'get',
      params,
    })
  },

  // 样品单分页列表
  page(params: SampleOrderQueryParams) {
    return request<R<PageResult<SampleOrder>>>({
      url: '/sales/sample-order/page',
      method: 'get',
      params,
    })
  },

  // 样品单详情
  getInfo(orderId: number) {
    return request<R<SampleOrder>>({
      url: `/sales/sample-order/${orderId}`,
      method: 'get',
    })
  },

  // 样品单产品明细（DEV-781：报价转样品后详情展示）
  getProducts(orderId: number) {
    return request<R<SalesOrderProduct[]>>({
      url: `/sales/sample-order/products/${orderId}`,
      method: 'get',
    })
  },

  // 打样工作台「来源单据」摘要（任务1438）：按样品单关联链收敛，服务端已剔除价格等敏感数据
  // 无来源单据时 data=null
  getSourceQuotationSummary(orderId: number) {
    return request<R<SampleSourceQuotation | null>>({
      url: `/sales/sample-order/${orderId}/source-quotation`,
      method: 'get',
    })
  },
  getSourceInquirySummary(orderId: number) {
    return request<R<SampleSourceInquiry | null>>({
      url: `/sales/sample-order/${orderId}/source-inquiry`,
      method: 'get',
    })
  },

  // 提交审核（附件双写收口 dev-20261014-028：改传附件引用 ID）
  submitRequest(orderId: number, attachmentRefIds?: number[]) {
    return request<R<void>>({
      url: `/sales/sample-order/submit-request/${orderId}`,
      method: 'put',
      params: { attachmentRefIds: attachmentRefIds?.length ? attachmentRefIds.join(',') : undefined },
    })
  },

  // 审核通过（附件双写收口 dev-20261014-028：改传附件引用 ID）
  approve(orderId: number, remark?: string, attachmentRefIds?: number[]) {
    return request<R<void>>({
      url: `/sales/sample-order/approve/${orderId}`,
      method: 'put',
      params: { remark, attachmentRefIds: attachmentRefIds?.length ? attachmentRefIds.join(',') : undefined },
    })
  },

  // 审核驳回（附件双写收口 dev-20261014-028：改传附件引用 ID）
  rejectReview(orderId: number, remark?: string, attachmentRefIds?: number[]) {
    return request<R<void>>({
      url: `/sales/sample-order/reject-review/${orderId}`,
      method: 'put',
      params: { remark, attachmentRefIds: attachmentRefIds?.length ? attachmentRefIds.join(',') : undefined },
    })
  },

  // 工程接单
  startEngineering(orderId: number, engineeringNote?: string) {
    return request<R<void>>({
      url: `/sales/sample-order/start-engineering/${orderId}`,
      method: 'put',
      params: { engineeringNote },
    })
  },

  // 工程标记样品完成
  markReady(orderId: number, sampleQty?: number) {
    return request<R<void>>({
      url: `/sales/sample-order/mark-ready/${orderId}`,
      method: 'put',
      params: { sampleQty },
    })
  },

  // 送样登记（附件双写收口 dev-20261014-028：改传附件引用 ID）
  sendSample(orderId: number, trackingNo?: string, attachmentRefIds?: number[]) {
    return request<R<void>>({
      url: `/sales/sample-order/send-sample/${orderId}`,
      method: 'put',
      params: { trackingNo, attachmentRefIds: attachmentRefIds?.length ? attachmentRefIds.join(',') : undefined },
    })
  },

  // 客户确认（附件双写收口 dev-20261014-028：改传附件引用 ID）
  confirm(orderId: number, clientName?: string, attachmentRefIds?: number[]) {
    return request<R<void>>({
      url: `/sales/sample-order/confirm/${orderId}`,
      method: 'put',
      params: { clientName, attachmentRefIds: attachmentRefIds?.length ? attachmentRefIds.join(',') : undefined },
    })
  },

  // 客户退回（附件双写收口 dev-20261014-028：改传附件引用 ID）
  rejectSample(orderId: number, rejectReason?: string, attachmentRefIds?: number[]) {
    return request<R<void>>({
      url: `/sales/sample-order/reject-sample/${orderId}`,
      method: 'put',
      params: { rejectReason, attachmentRefIds: attachmentRefIds?.length ? attachmentRefIds.join(',') : undefined },
    })
  },

  // 转量产
  convertToProduction(orderId: number, items?: SampleConvertItem[], extras?: SampleConvertExtras) {
    const params = extras
      ? Object.fromEntries(
          Object.entries(extras).filter(([, value]) => value != null && value !== '')
        )
      : undefined
    return request<R<SampleOrder>>({
      url: `/sales/sample-order/convert-to-production/${orderId}`,
      method: 'put',
      data: items ?? null,
      params,
    })
  },

  // 转量产（2026-09-07 复用标准订单新增表单：整单预填样品数据提交，数量/单价可改）
  convertSample(orderId: number, dto?: SampleConvertDTO) {
    return request<R<SampleOrder>>({
      url: `/sales/sample-order/${orderId}/convert`,
      method: 'post',
      data: dto,
    })
  },

  // 转量产 · 产品标准化窗口（DEV-xxx）
  convertCheck(orderId: number) {
    return request<R<SampleConvertCheck>>({
      url: `/sales/sample-order/convert-check/${orderId}`,
      method: 'get',
    })
  },

  // 转量产 · 资料转移提醒（DEV-1228：发布任务给工程执行资料转移，不再直接转移）
  transferRemind(orderId: number) {
    return request<R<SampleTransferReminder>>({
      url: `/sample/transfer/remind/${orderId}`,
      method: 'post',
    })
  },

  // 作废
  cancel(orderId: number, cancelReason?: string) {
    return request<R<void>>({
      url: `/sales/sample-order/cancel/${orderId}`,
      method: 'put',
      params: cancelReason ? { cancelReason } : undefined,
    })
  },

  // 退回后重新打样
  restartEngineering(orderId: number) {
    return request<R<void>>({
      url: `/sales/sample-order/restart-engineering/${orderId}`,
      method: 'put',
    })
  },

  // 工程接单确认
  acceptEngineering(orderId: number) {
    return request<R<void>>({
      url: `/sales/sample-order/accept-engineering/${orderId}`,
      method: 'put',
    })
  },

  // 工程拒单
  rejectEngineering(orderId: number, rejectReason: string) {
    return request<R<void>>({
      url: `/sales/sample-order/reject-engineering/${orderId}`,
      method: 'put',
      params: { rejectReason },
    })
  },

  // 更新打样当前工序（工序单元：材料+工艺说明+耗时；材料JSON走body，8-03避免长URL）
  updateProcess(
    orderId: number,
    process: string,
    materials?: string | null,
    processNote?: string,
    durationMinutes?: number
  ) {
    return request<R<void>>({
      url: `/sales/sample-order/update-process/${orderId}`,
      method: 'put',
      data: { process, materials, processNote, durationMinutes },
    })
  },

  // 查询打样工序历史（roundNo 可选，DEV-500 按轮次过滤）
  listProcesses(orderId: number, roundNo?: number) {
    return request<R<SampleProcess[]>>({
      url: `/sales/sample-order/processes/${orderId}`,
      method: 'get',
      params: roundNo ? { roundNo } : undefined,
    })
  },

  // 保存打样工序计划（多选标准工序，整单覆盖当前轮次）
  saveProcessPlan(orderId: number, data: SampleProcessPlanDTO) {
    return request<R<SampleProcess[]>>({
      url: `/sales/sample-order/processes/${orderId}/plan`,
      method: 'put',
      data,
    })
  },

  // 统一保存打样方案；独立路由确保旧后端不会按旧覆盖语义误处理备注单改。
  saveScheme(orderId: number, data: SampleProcessPlanDTO) {
    return request<R<SampleProcess[]>>({
      url: `/sales/sample-order/processes/${orderId}/scheme`,
      method: 'put',
      data,
    })
  },


  // 推进打样工序状态（开始/完成，可带耗时/说明/材料）
  updateProcessItemStatus(orderId: number, processId: number, data: SampleProcessStatusDTO) {
    return request<R<SampleProcess>>({
      url: `/sales/sample-order/processes/${orderId}/item/${processId}/status`,
      method: 'put',
      data,
    })
  },

  // 查询打样BOM物料清单
  listBom(orderId: number) {
    return request<R<SampleBomItem[]>>({
      url: `/sales/sample-order/bom/${orderId}`,
      method: 'get',
    })
  },

  // 打样工作台「复制打样方案 → 成品方案」只读带出（dev-20261012-012）
  getProductPlan(orderId: number) {
    return request<R<SampleProductPlan>>({
      url: `/sales/sample-order/${orderId}/product-plan`,
      method: 'get',
    })
  },

  // 保存打样BOM物料清单（覆盖当前轮次）
  saveBom(orderId: number, items: SampleBomItem[], roundNo?: number) {
    return request<R<SampleBomItem[]>>({
      url: `/sales/sample-order/bom/${orderId}`,
      method: 'put',
      params: roundNo ? { roundNo } : undefined,
      data: items,
    })
  },

  // 删除单条打样BOM
  deleteBomItem(bomId: number) {
    return request<R<void>>({
      url: `/sales/sample-order/bom/${bomId}`,
      method: 'delete',
    })
  },

  // 录入打样成本/工时
  getPickCost(orderId: number, roundNo?: number) {
    return request<R<SamplePickCostSummary>>({
      url: `/sales/sample-order/${orderId}/pick-cost`,
      method: 'get',
      params: { roundNo },
    })
  },

  recalculatePickCost(orderId: number, roundNo?: number) {
    return request<R<SamplePickCostSummary>>({
      url: `/sales/sample-order/${orderId}/pick-cost/recalculate`,
      method: 'put',
      params: { roundNo },
    })
  },

  // 录入打样成本/工时
  recordCost(orderId: number, cost?: number, workHours?: number) {
    return request<R<void>>({
      url: `/sales/sample-order/record-cost/${orderId}`,
      method: 'put',
      params: { cost, workHours },
    })
  },

  // 产品资料转移（DEV-505：建档产品/BOM/工艺路线）
  transfer(orderId: number) {
    return request<R<SampleTransferResult>>({
      url: `/sales/sample-order/transfer/${orderId}`,
      method: 'post',
    })
  },

  // 查询打样轮次快照
  getRounds(orderId: number) {
    return request<R<SampleRound[]>>({
      url: `/sales/sample-order/rounds/${orderId}`,
      method: 'get',
    })
  },

  // 打样汇总（总工时+材料成本，DEV-526 打样平台进度展示用）
  getSummary(orderId: number) {
    return request<R<SampleSummary>>({
      url: `/sales/sample-order/summary/${orderId}`,
      method: 'get',
    })
  },

  // 状态选项
  getStatusOptions() {
    return request<R<SampleStatusOption[]>>({
      url: '/sales/sample-order/status-options',
      method: 'get',
    })
  },

  // ===== 样品需求单会签 QR-065（dev-20261010-028）=====
  // 会签记录
  listRequisitionSigns(orderId: number) {
    return request<R<SampleRequisitionSign[]>>({
      url: `/sales/sample-order/${orderId}/requisition-signs`,
      method: 'get',
    })
  },
  // 会签（role=SALES/APPROVE/DEPT）
  signRequisition(orderId: number, role: string, approved: boolean, comment?: string) {
    return request<R<SampleRequisitionSign>>({
      url: `/sales/sample-order/${orderId}/requisition-sign`,
      method: 'put',
      params: { role, approved, comment },
    })
  },

  // ===== 打样不良原因及改善记录（dev-20261010-028）=====
  listDefects(orderId: number) {
    return request<R<SampleDefectRecord[]>>({
      url: `/sales/sample-order/${orderId}/defects`,
      method: 'get',
    })
  },
  addDefect(orderId: number, data: SampleDefectRecordDTO) {
    return request<R<SampleDefectRecord>>({
      url: `/sales/sample-order/${orderId}/defects`,
      method: 'post',
      data,
    })
  },
  deleteDefect(id: number) {
    return request<R<void>>({
      url: `/sales/sample-order/defects/${id}`,
      method: 'delete',
    })
  },

  // ===== 派单给工程（dev-20261207-020）：只登记被派人，不改主状态 =====
  dispatchEngineering(orderId: number, toUserId: number, toName: string) {
    return request<R<Record<string, unknown>>>({
      url: `/sales/sample-order/dispatch/${orderId}`,
      method: 'put',
      params: { toUserId, toName },
    })
  },
  cancelDispatch(orderId: number) {
    return request<R<Record<string, unknown>>>({
      url: `/sales/sample-order/dispatch-cancel/${orderId}`,
      method: 'put',
    })
  },
}
