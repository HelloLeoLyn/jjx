import request from '@/utils/request'
import type { R } from '@/types'
import type { LocationLeafOption, LocationNode } from '@/types/inventory/location'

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
  list: (params: { keyword?: string; availableOnly?: boolean; locationId?: number } = {}) =>
    request.get<R<{ records: InkLocation[]; total: number; freeCount: number }>>(base, { params }),
  /** 左侧 WH-INK 库位树：复用仓库库位逐层懒加载，首屏只取区，展开后按 parentId 取下一层 */
  treeChildren: (warehouseId: number, parentId?: number | null) =>
    request.get<R<LocationNode[]>>(`${base}/tree/children`, {
      params: parentId == null ? { warehouseId } : { warehouseId, parentId },
    }),
  /** 已登记油墨位详情（位置选择器回显） */
  detail: (locationId: number) => request.get<R<InkLocation | null>>(`${base}/${locationId}`),
  /** 油墨仓 WH-INK 的仓库ID；选择器锁定油墨仓 */
  warehouse: () => request.get<R<number>>(`${base}/warehouse`),
  /** 新增油墨位候选：WH-INK 现有启用末级、尚未登记为油墨位的库位 */
  registerLeaves: (keyword = '', limit = 50) =>
    request.get<R<LocationLeafOption[]>>(`${base}/register-leaves`, {
      params: { keyword: keyword || undefined, limit },
    }),
  /** 新增油墨位：已选库位回显 */
  registerLeaf: (locationId: number) =>
    request.get<R<LocationLeafOption | null>>(`${base}/register-leaves/${locationId}`),
  create: (input: InkLocationRegisterInput) => request.post<R<number>>(base, input),
  update: (code: string, input: InkLocationAreaInput) =>
    request.put<R<void>>(`${base}/${encodeURIComponent(code)}`, input),
  status: (code: string, enabled: boolean) =>
    request.put<R<void>>(`${base}/${encodeURIComponent(code)}/status`, { enabled }),
  move: (
    batchId: number,
    input: { toLocationId: number; expectedRevision: number; reason: string }
  ) => request.post<R<void>>(`${base}/batches/${batchId}/moves`, input),
  history: (code: string) =>
    request.get<R<InkLocationMove[]>>(`${base}/${encodeURIComponent(code)}/moves`),
  legacy: () => request.get<R<LegacyInkLocation[]>>(`${base}/legacy`),
}
