import request from '@/utils/request'
import type { R } from '@/types'

export interface InkMaterial { materialId?: number; name: string; weight: number; percentage?: number }
export interface InkBatch {
  batchId: number; revision: number; /** 调配单号 INK-yyMM-####，创建时生成、只读 */ batchNo?: string
  tankNo: string; colorNo: string; colorSample: string; colorSampleNote?: string
  machineType: string; /** 旧「存放位置」，仅历史 content_json 可能返回；新记录不再写入 */ location?: string | null
  solvent: string; worker: string; mixedDate: string; remainingGrams: number
  productId?: number | null; productName?: string | null
  sourceType?: string | null; sourceId?: number | null; sourceNo?: string | null; sourceProcess?: string | null
  status: string; totalGrams?: number; materials: InkMaterial[]
  history?: { by: string; at: string; reason: string; before?: Record<string, unknown>; after: Record<string, unknown> }[]
}
export type InkBatchSave = Omit<InkBatch, 'batchId' | 'revision' | 'history' | 'batchNo' | 'location'> & { expectedRevision?: number; reason?: string }
export const inkBatchApi = {
  printRecords: (productId: number) => request.get<R<InkBatch[]>>('/engineering/printing/ink-batches/print-records', { params: { productId } }),
  list: (params: { keyword?: string; colorNo?: string; available?: boolean; productId?: number; pageNum?: number; pageSize?: number }) =>
    request.get<R<{ records: InkBatch[]; total: number }>>('/engineering/printing/ink-batches', { params }),
  detail: (id: number) => request.get<R<InkBatch>>(`/engineering/printing/ink-batches/${id}`),
  locations: () => request.get<R<string[]>>('/engineering/printing/ink-batches/locations'),
  create: (value: InkBatchSave) => request.post<R<InkBatch>>('/engineering/printing/ink-batches', value),
  update: (id: number, value: InkBatchSave) => request.put<R<InkBatch>>(`/engineering/printing/ink-batches/${id}`, value),
}
