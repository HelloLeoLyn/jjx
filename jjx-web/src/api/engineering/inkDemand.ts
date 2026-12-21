import request from '@/utils/request'
import type { R } from '@/types'
import type { InkBatchSave } from './inkBatch'
import type { InkLedgerBatch } from './inkLedger'
export interface InkDemandLine {
  lineId: number
  colorNo: string
  demandGrams: number
  remainingGrams: number
  fulfilledGrams?: number
  receivedGrams?: number
  availableGrams?: number
  gapGrams?: number
  reservedGrams?: number
  /** 有效覆盖来源（与生产工单开工门禁同一口径）：有效 PLANNED 调配、有效 POSTED 领用、有效 ACTIVE 库存预占。 */
  effectivePlannedGrams?: number
  effectivePostedGrams?: number
  effectiveReservedGrams?: number
  /** 有效覆盖合计 = 有效调配 + 有效领用 + 有效预占；排除无效批次/释放/红冲记录，不重复计算。 */
  effectiveCoveredGrams?: number
  /** 剩余未覆盖 = 需求 - 有效覆盖（不小于 0）。 */
  uncoveredGrams?: number
  /** 覆盖状态码，见 InkCoverageStatusEnum；与需求状态 status 相互独立。 */
  coverageStatus?: string
  allocations?: InkDemandAllocation[]
}
/** 需求行与调配批次/领用流水的分配明细（009）：PLANNED=计划，POSTED=已过账。 */
export interface InkDemandAllocation {
  allocationId: number
  lineId: number
  batchId: number
  batchNo?: string
  tankNo?: string
  ledgerId?: number | null
  grams: number
  status: string
  postedTime?: string | null
  valid?: boolean
  reversed?: boolean
}
export interface InkDemand {
  demandId: number
  demandNo: string
  sourceType: string
  sourceId?: number
  sourceNo: string
  sourceRoundNo?: number | null
  sourceProcessId?: number | null
  nature: string
  status: string
  remark?: string
  closeReason?: string
  createBy: string
  lines: InkDemandLine[]
}
export interface InkReservation {
  reservationId: number
  lineId: number
  batchId: number
  grams: number
  colorNo: string
  demandNo: string
  createBy: string
}
export interface DemandBatch extends InkLedgerBatch {
  reservedGrams: number
  freeGrams: number
  reservations: InkReservation[]
}
export interface InkGap {
  colorNo: string
  needGrams: number
  availableGrams: number
  gapGrams: number
}
/** 009 合并调墨拣选池：未关闭的消耗需求行。 */
export interface InkOpenLine {
  lineId: number
  demandId: number
  demandNo: string
  sourceType: string
  sourceNo?: string | null
  status: string
  colorNo: string
  demandGrams: number
  postedGrams: number
  /** 已调配待领用：status=PLANNED 且对应调配批次非 VOID/CANCELLED 的分配克数合计。 */
  plannedGrams: number
  /** 未领用：需求 − 已领用（保留原字段语义）。 */
  remainingGrams: number
  /** 可调配余量：需求 − 已领用 − 已调配待领用（不小于 0）。 */
  mixableGrams: number
}
/** 共用需求选择器（dev-20261213-022）的选定结果：色号、行ID、建议克数与参与行。 */
export interface DemandLineSelection {
  colorNo: string
  lineIds: number[]
  suggestedGrams: number
  lines: InkOpenLine[]
}
/** 009 合并调墨预检结果：同色号、建议克数、参与行。 */
export interface InkMixLine {
  lineId: number
  demandId: number
  demandNo: string
  sourceNo?: string | null
  colorNo: string
  demandGrams: number
  postedGrams: number
  remainingGrams: number
}
export interface InkMixPlan {
  colorNo: string
  suggestedGrams: number
  lines: InkMixLine[]
}
export interface InkMixResult {
  batchId: number
  batchNo?: string
  plannedGrams?: number
  replayed: boolean
}
export interface InkDemandCreate {
  sourceType: string
  sourceId?: number
  sourceNo?: string
  nature: string
  requestId: string
  remark: string
  lines: { colorNo: string; grams: number }[]
  /** 打样来源：真实样品单 + 当前轮次 + 印刷工序（生产/手工不传）。 */
  sourceRoundNo?: number
  sourceProcessId?: number
}
const base = '/engineering/printing/ink-demands'
export const inkDemandApi = {
  list: (params: { keyword?: string; pageNum?: number; pageSize?: number }) =>
    request.get<R<{ records: InkDemand[]; total: number }>>(base, { params }),
  detail: (id: number) => request.get<R<InkDemand>>(`${base}/${id}`),
  /** 打样工作台：按真实样品单+轮次(+印刷工序)读取当前需求。 */
  sample: (params: { sampleOrderId: number; roundNo: number; processId?: number }) =>
    request.get<R<InkDemand[]>>(`${base}/sample`, { params }),
  create: (input: InkDemandCreate) => request.post<R<InkDemand>>(base, input),
  orderDemands: (id: number) => request.get<R<InkDemand[]>>(`${base}/orders/${id}/active`),
  createForOrder: (id: number, input: InkDemandCreate) => request.post<R<{ reused: boolean; demand: InkDemand }>>(`${base}/orders/${id}/consume`, input),
  orderColors: (id: number) => request.get<R<string[]>>(`${base}/orders/${id}/colors`),
  gaps: () => request.get<R<InkGap[]>>(`${base}/gaps`),
  reservations: () => request.get<R<InkReservation[]>>(`${base}/reservations`),
  openLines: (colorNo?: string) =>
    request.get<R<InkOpenLine[]>>(`${base}/open-lines`, { params: { colorNo } }),
  mixPlan: (lineIds: number[]) => request.post<R<InkMixPlan>>(`${base}/mix-plan`, { lineIds }),
  /** 合并调墨：与调配单入库同一事务，成功后逐行生成 PLANNED 分配；requestId 幂等。 */
  mixCreate: (batch: InkBatchSave, mix: { requestId: string; lineIds: number[] }) =>
    request.post<R<InkMixResult>>(`${base}/mix`, { batch, mix }),
  batches: (id: number) => request.get<R<DemandBatch[]>>(`${base}/lines/${id}/batches`),
  reserve: (id: number, input: { batchId: number; grams: number; requestId: string }) =>
    request.post<R<void>>(`${base}/lines/${id}/reservations`, input),
  allocate: (
    id: number,
    input: { batchId?: number; ledgerId?: number; grams: number; requestId: string }
  ) => request.post<R<void>>(`${base}/lines/${id}/allocations`, input),
  close: (id: number, reason: string) => request.post<R<void>>(`${base}/${id}/close`, { reason }),
}
