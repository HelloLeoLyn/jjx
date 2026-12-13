import request from '@/utils/request'
import type { R } from '@/types'

export interface InkLocation {
  locationId: number
  code: string
  name: string
  area: string
  capacity: number
  status: string
  enabled: boolean
  free: boolean
  parentId?: number
  batchId?: number
  batchNo?: string
  colorNo?: string
  remainingGrams?: number
  revision?: number
}
export interface InkLocationInput {
  code: string
  name: string
  area: string
  parentId?: number
}
export interface InkLocationMove {
  moveId: number
  batchId: number
  fromCode?: string
  toCode: string
  operator: string
  reason: string
  moveTime: string
}
export interface LegacyInkLocation {
  batchId: number
  batchNo: string
  legacyText: string
  revision: number
}
const base = '/engineering/printing/ink-locations'
export const inkLocationApi = {
  list: (params: { keyword?: string; availableOnly?: boolean } = {}) =>
    request.get<R<{ records: InkLocation[]; total: number; freeCount: number }>>(base, { params }),
  create: (input: InkLocationInput) => request.post<R<number>>(base, input),
  update: (code: string, input: InkLocationInput) =>
    request.put<R<void>>(`${base}/${encodeURIComponent(code)}`, input),
  status: (code: string, enabled: boolean) =>
    request.put<R<void>>(`${base}/${encodeURIComponent(code)}/status`, { enabled }),
  move: (batchId: number, input: { toCode: string; expectedRevision: number; reason: string }) =>
    request.post<R<void>>(`${base}/batches/${batchId}/moves`, input),
  history: (code: string) =>
    request.get<R<InkLocationMove[]>>(`${base}/${encodeURIComponent(code)}/moves`),
  legacy: () => request.get<R<LegacyInkLocation[]>>(`${base}/legacy`),
}
