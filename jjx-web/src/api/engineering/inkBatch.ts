import request from '@/utils/request'
import type { R } from '@/types'

export interface InkMaterialInput { materialId?: number; name: string; weight: number }
/** percentage 是服务端计算的展示值，不属于保存命令。 */
export interface InkMaterial extends InkMaterialInput { percentage?: number }
/** dev-20261216-008：原料在 WH-RAW 的可用量（按原料单位；supported=false 时 message 给出原因）。 */
export interface InkRawStock {
  materialId: number
  materialCode?: string | null
  materialName?: string | null
  unit?: string | null
  available: number
  supported: boolean
  message?: string | null
}
export interface InkBatch {
  batchId: number; revision: number; /** 调配单号 INK-yyMM-####，创建时生成、只读 */ batchNo?: string
  tankNo: string; /** 油墨位置权威引用（inventory_storage_location.location_id） */ locationId?: number | null
  /** 小格号 1-99；空=占整格 */
  slotNo?: number | null
  colorNo: string; colorSample: string; colorSampleNote?: string
  machineType: string; /** 旧「存放位置」，仅历史 content_json 可能返回；新记录不再写入 */ location?: string | null
  solvent: string; worker: string; mixedDate: string; remainingGrams: number
  productId?: number | null; productName?: string | null
  sourceType?: string | null; sourceId?: number | null; sourceNo?: string | null; sourceProcess?: string | null
  /** 用途（备货/试调/客户样品，见 InkBatchPurposeEnum）；与 plannedGrams 一样只存 content_json，老数据为空。 */
  purpose?: string | null
  /** 计划调墨量(g)，只存 content_json；老数据为空。 */
  plannedGrams?: number | null
  status: string; totalGrams?: number; materials: InkMaterial[]
  history?: { by: string; at: string; reason: string; before?: Record<string, unknown>; after?: Record<string, unknown> }[]
}
/** 显式列出写入字段，详情新增展示字段不会自动成为保存参数。 */
export type InkBatchSave = Pick<InkBatch,
  'tankNo' | 'colorNo' | 'colorSample' | 'colorSampleNote' | 'machineType' | 'productId' |
  'sourceType' | 'sourceId' | 'sourceNo' | 'sourceProcess' | 'solvent' | 'worker' |
  'mixedDate' | 'remainingGrams' | 'status' | 'purpose' | 'plannedGrams'
> & { locationId?: number | string | null; slotNo?: number | null; materials: InkMaterialInput[]; expectedRevision?: number; reason?: string }

/** 位置选择器回传字符串 location_id，提交边界统一转数字。 */
function locationIdOf(value: number | string | null | undefined): number | undefined {
  if (value === null || value === undefined || value === '') return undefined
  const parsed = Number(value)
  return Number.isFinite(parsed) ? parsed : undefined
}

/** 在唯一提交边界组装命令，不修改仍用于展示的详情/表单（dev-20261212-009）。 */
function saveCommand(value: InkBatchSave): InkBatchSave {
  return {
    tankNo: value.tankNo,
    locationId: locationIdOf(value.locationId),
    ...(value.slotNo == null ? {} : { slotNo: value.slotNo }),
    colorNo: value.colorNo,
    colorSample: value.colorSample,
    colorSampleNote: value.colorSampleNote,
    machineType: value.machineType,
    productId: value.productId,
    sourceType: value.sourceType,
    sourceId: value.sourceId,
    sourceNo: value.sourceNo,
    sourceProcess: value.sourceProcess,
    solvent: value.solvent,
    worker: value.worker,
    mixedDate: value.mixedDate,
    remainingGrams: value.remainingGrams,
    status: value.status,
    purpose: value.purpose,
    plannedGrams: value.plannedGrams,
    expectedRevision: value.expectedRevision,
    reason: value.reason,
    materials: value.materials.map(({ materialId, name, weight }) => ({ materialId, name, weight })),
  }
}
export const inkBatchApi = {
  printRecords: (productId: number) => request.get<R<InkBatch[]>>('/engineering/printing/ink-batches/print-records', { params: { productId } }),
  list: (params: { keyword?: string; colorNo?: string; available?: boolean; productId?: number; pageNum?: number; pageSize?: number }) =>
    request.get<R<{ records: InkBatch[]; total: number }>>('/engineering/printing/ink-batches', { params }),
  detail: (id: number) => request.get<R<InkBatch>>(`/engineering/printing/ink-batches/${id}`),
  locations: () => request.get<R<string[]>>('/engineering/printing/ink-batches/locations'),
  /** 008：一次批量查询原料行在原料仓 WH-RAW 的可用量。 */
  rawStock: (materialIds: number[]) => request.get<R<InkRawStock[]>>('/engineering/printing/ink-batches/raw-stock', { params: { materialIds: materialIds.join(',') } }),
  create: (value: InkBatchSave) => request.post<R<InkBatch>>('/engineering/printing/ink-batches', saveCommand(value)),
  update: (id: number, value: InkBatchSave) => request.put<R<InkBatch>>(`/engineering/printing/ink-batches/${id}`, saveCommand(value)),
  /** 011：撤销调配（未领用且原料出库可红冲）；报废仍走 update status=VOID。 */
  cancel: (id: number, reason: string) => request.post<R<InkBatch>>(`/engineering/printing/ink-batches/${id}/cancel`, { reason }),
}
