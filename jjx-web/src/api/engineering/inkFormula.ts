import request from '@/utils/request'
import type { R } from '@/types'

/** 配方原料行（详情/带出返回）：materialId + 每标准批克数（g）。 */
export interface InkFormulaLine {
  lineId?: number
  materialId: number
  materialName?: string
  grams: number
  sortOrder?: number
}

/** 标准配方头（列表返回 lineCount/totalGrams，详情/带出返回 lines）。 */
export interface InkFormula {
  formulaId: number
  colorNo: string
  name: string
  /** CommonStatusEnum：1=启用，0=停用 */
  status: number
  remark?: string | null
  createBy?: string
  updateBy?: string
  createTime?: string
  updateTime?: string
  lineCount?: number
  totalGrams?: number
  lines?: InkFormulaLine[]
}

export interface InkFormulaSaveLine {
  materialId: number
  grams: number
}

/** 配方保存命令：不接收原料名称快照，服务端按物料档案回填。 */
export interface InkFormulaSave {
  colorNo: string
  name?: string
  status: number
  remark?: string
  lines: InkFormulaSaveLine[]
}

/** 按色号取启用配方：多条启用时 formula 为最近更新的一条，selection=LATEST 且 message 说明。 */
export interface InkFormulaEnabledResult {
  colorNo: string
  formula: InkFormula | null
  enabledCount: number
  disabledCount: number
  selection?: string
  message?: string | null
}

export interface InkPreviousMaterial {
  materialId?: number | null
  name: string
  weight: number
}

/** 同色号上一罐（最近一张未撤销且有原料明细的调配单）。 */
export interface InkPreviousFormula {
  batchId: number
  batchNo?: string
  colorNo: string
  tankNo?: string
  slotNo?: number | null
  status?: string
  totalGrams: number
  materials: InkPreviousMaterial[]
}

const base = '/engineering/printing/ink-formulas'
export const inkFormulaApi = {
  list: (params: { keyword?: string; colorNo?: string; status?: number; pageNum?: number; pageSize?: number }) =>
    request.get<R<{ records: InkFormula[]; total: number }>>(base, { params }),
  detail: (id: number) => request.get<R<InkFormula>>(`${base}/${id}`),
  enabled: (colorNo: string) => request.get<R<InkFormulaEnabledResult>>(`${base}/enabled`, { params: { colorNo } }),
  lastBatch: (colorNo: string) => request.get<R<InkPreviousFormula | null>>(`${base}/last-batch`, { params: { colorNo } }),
  create: (value: InkFormulaSave) => request.post<R<InkFormula>>(base, value),
  update: (id: number, value: InkFormulaSave) => request.put<R<InkFormula>>(`${base}/${id}`, value),
  updateStatus: (id: number, enabled: boolean) => request.put<R<InkFormula>>(`${base}/${id}/status`, { enabled }),
  remove: (id: number) => request.delete<R<void>>(`${base}/${id}`),
}
