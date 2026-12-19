import request from '@/utils/request'
import type { R } from '@/types'
import type { LocationLeafOption, LocationNode } from '@/types/inventory/location'

export interface InkLocationBatch {
  batchId: number
  batchNo?: string
  colorNo?: string
  remainingGrams?: number
  revision?: number
  /** 小格号 1-99；空=整格 */
  slotNo?: number | null
}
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
  /** 当前占用序号（整格占用时为空） */
  occupiedSlots?: number[]
  /** 可用空闲序号数量（整格占用时为 0） */
  freeSlotCount?: number
  /** 是否被整格批次占用 */
  wholeOccupied?: boolean
  batches?: InkLocationBatch[]
  batchId?: number
  batchNo?: string
  colorNo?: string
  remainingGrams?: number
  revision?: number
  slotNo?: number | null
}
export interface InkLocationSlotSummary {
  locationId: number
  locationCode?: string
  capacity?: number
  maxSlot: number
  wholeOccupied: boolean
  occupiedSlots: number[]
  freeSlots: number[]
  freeSlotCount: number
}
export interface InkLocationRegisterInput {
  locationId: number
  area?: string
}
export interface InkLocationAreaInput {
  area?: string
}
export interface InkLocationMove {
  moveId: number
  batchId: number
  fromCode?: string
  toCode: string
  fromSlot?: number | null
  toSlot?: number | null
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
  list: (params: { keyword?: string; availableOnly?: boolean; locationId?: number; limit?: number; offset?: number } = {}) =>
    request.get<R<{ records: InkLocation[]; total: number; freeCount: number }>>(base, { params }),
  /** 调配位置选择器：WH-INK 启用末级库位（含已登记/未登记），关键字与 offset 分页 */
  leaves: (params: { keyword?: string; limit?: number; offset?: number } = {}) =>
    request.get<R<{ records: LocationLeafOption[]; total: number }>>(base + '/leaves', { params }),
  /** 调配位置选择器回显：WH-INK 库位（不要求已登记油墨位） */
  leaf: (locationId: number) =>
    request.get<R<LocationLeafOption | null>>(base + '/leaves/' + locationId),
  /** 左侧 WH-INK 库位树：复用仓库库位逐层懒加载，首屏只取区，展开后按 parentId 取下一层 */
  treeChildren: (warehouseId: number, parentId?: number | null) =>
    request.get<R<LocationNode[]>>(`${base}/tree/children`, {
      params: parentId == null ? { warehouseId } : { warehouseId, parentId },
    }),
  /** 已登记油墨位详情（位置选择器回显） */
  detail: (locationId: number) => request.get<R<InkLocation | null>>(`${base}/${locationId}`),
  /** 指定位置已占/空闲小格号；excludeBatchId 用于编辑当前批次时排除自身 */
  slots: (locationId: number, excludeBatchId?: number) =>
    request.get<R<InkLocationSlotSummary>>(`${base}/${locationId}/slots`, {
      params: excludeBatchId == null ? {} : { excludeBatchId },
    }),
  /** 油墨仓 WH-INK 的仓库ID；选择器锁定油墨仓 */
  warehouse: () => request.get<R<number>>(`${base}/warehouse`),
  /** 新增油墨位候选：WH-INK 现有启用末级、尚未登记为油墨位的库位 */
  registerLeaves: (keyword = '', limit = 50) =>
    request.get<R<LocationLeafOption[]>>(`${base}/register-leaves`, {
      params: { keyword: keyword || undefined, limit },
    }),
  /** 新增油墨位：已选库位回显 */
  registerLeaf: (locationId: number) =>
    request.get<R<LocationLeafOption | null>>(base + '/register-leaves/' + locationId),
  create: (input: InkLocationRegisterInput) => request.post<R<number>>(base, input),
  update: (code: string, input: InkLocationAreaInput) =>
    request.put<R<void>>(`${base}/${encodeURIComponent(code)}`, input),
  status: (code: string, enabled: boolean) =>
    request.put<R<void>>(`${base}/${encodeURIComponent(code)}/status`, { enabled }),
  move: (
    batchId: number,
    input: { toLocationId: number; toSlotNo?: number | null; expectedRevision: number; reason: string }
  ) => request.post<R<void>>(`${base}/batches/${batchId}/moves`, input),
  history: (code: string) =>
    request.get<R<InkLocationMove[]>>(`${base}/${encodeURIComponent(code)}/moves`),
  legacy: () => request.get<R<LegacyInkLocation[]>>(`${base}/legacy`),
}
