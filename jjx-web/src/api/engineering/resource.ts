import request from '@/utils/request'
import type { R } from '@/types'
import type { LocationLeafOption } from '@/types/inventory/location'

export interface DieFilterParams {
  keyword?: string
  status?: string
  onlyBorrowed?: boolean
  setCondition?: string
  /** true=只看已关联已建档产品的有效刀模；false=只看待关联（dev-20261205-020） */
  effective?: boolean
}

const base = '/engineering/resources'

export const engineeringResourceApi = {
  frames: (params?: Record<string, unknown>) => request.get(`${base}/screen-frames`, { params }),
  /** 网框最近使用存放位置（任务码 dev-20261212-008）：自由文本候选，最近使用倒序，后端最多 20 条 */
  frameLocations: () => request.get<R<string[]>>(`${base}/screen-frames/locations`),
  saveFrame: (data: Record<string, unknown>) => request.post(`${base}/screen-frames`, data),
  createPlate: (data: Record<string, unknown>) => request.post(`${base}/screen-plates`, data),
  washFrame: (id: number, description?: string) =>
    request.post(`${base}/screen-frames/${id}/wash`, { description }),
  frameAction: (id: number, data: Record<string, unknown>) =>
    request.post(`${base}/screen-frames/${id}/actions`, data),
  dies: (params?: DieFilterParams & { pageNum?: number; pageSize?: number }) =>
    request.get(`${base}/dies`, { params }),
  /** 刀模最近使用存放位置（任务码 dev-20261212-008） */
  dieLocations: () => request.get<R<string[]>>(`${base}/dies/locations`),
  /** 刀模库位选择器使用的刀模仓ID（WH-DIE，dev-20261215-022） */
  dieLocationWarehouse: () => request.get<R<number>>(`${base}/dies/location-warehouse`),
  /** 刀模库位选择器：WH-DIE 启用末级位远程搜索（工程权限，不依赖库存库位查看权限） */
  dieLocationLeaves: (keyword = '', limit = 50) =>
    request.get<R<LocationLeafOption[]>>(`${base}/dies/location-leaves`, {
      params: { keyword: keyword || undefined, limit },
    }),
  /** 刀模库位选择器：已选库位回显 */
  dieLocationLeaf: (locationId: number) =>
    request.get<R<LocationLeafOption>>(`${base}/dies/location-leaves/${locationId}`),
  /** 刀模使用记录（dev-20261202-008）：领用/归还 */
  dieUsages: (id: number) => request.get(`${base}/dies/${id}/usages`),
  borrowDie: (id: number, data: Record<string, unknown>) =>
    request.post(`${base}/dies/${id}/usages`, data),
  returnDie: (usageId: number, data: { quantity: number; requestId: string; remark?: string }) =>
    request.post(`${base}/die-usages/${usageId}/return`, data),
  /** 刀模台账导出（dev-20261202-006）：与列表同筛选口径 */
  exportDies: (params?: DieFilterParams) =>
    request.get(`${base}/dies/export`, { params, responseType: 'blob' }),
  saveDie: (data: Record<string, unknown>) => request.post(`${base}/dies`, data),
  /** 存量刀模手动关联已建档产品（dev-20261205-020）：不自动回填，由操作员逐个关联 */
  associateDieProducts: (id: number, productIds: number[]) =>
    request.post(`${base}/dies/${id}/products`, { productIds }),
  /** 解除刀模与产品的关联（机种号保留为待关联） */
  unlinkDieProduct: (id: number, productId: number) =>
    request.post(`${base}/dies/${id}/products/${productId}/unlink`, {}),
  dieAction: (id: number, data: Record<string, unknown>) =>
    request.post(`${base}/dies/${id}/actions`, data),
  /** 网版导入：下载模板（2026-09-21） */
  frameImportTemplate: () =>
    request.get(`${base}/screen-frames/import-template`, { responseType: 'blob' }),
  /** 网版导入：上传 Excel（网框 + 当前版面，按网框编号 upsert） */
  importFrames: (file: File) => {
    const fd = new FormData()
    fd.append('file', file)
    return request.post(`${base}/screen-frames/import`, fd, {
      headers: { 'Content-Type': 'multipart/form-data' },
    })
  },
  /** 刀模导入：下载模板（2026-09-21） */
  dieImportTemplate: () => request.get(`${base}/dies/import-template`, { responseType: 'blob' }),
  /** 刀模导入：上传 Excel（按刀模编号 upsert） */
  importDies: (file: File) => {
    const fd = new FormData()
    fd.append('file', file)
    return request.post(`${base}/dies/import`, fd, {
      headers: { 'Content-Type': 'multipart/form-data' },
    })
  },
  importDieRegister: (file: File, preview = true) => {
    const fd = new FormData()
    fd.append('file', file)
    return request.post(`${base}/dies/import-register`, fd, { params: { preview } })
  },
  products: (type: string, id: number) => request.get(`${base}/${type}/${id}/products`),
  /** 反查：某产品关联的工程资源（目前支持 DIE 刀模；dev-20260929-023） */
  byProduct: (type: string, productId: number) =>
    request.get(`${base}/${type}/by-product/${productId}`),
  replaceProducts: (type: string, id: number, productIds: number[], purpose?: string) =>
    request.put(`${base}/${type}/${id}/products`, { productIds, purpose }),
  maintenance: (type: string, id: number) => request.get(`${base}/${type}/${id}/maintenance`),

  screenProducts: (keyword = '', pageNum = 1, pageSize = 20) =>
    request.get<R<{ records: { productId: number; productCode: string; productName: string; machineModel?: string }[]; total: number }>>('/engineering/printing/screen-products', { params: { keyword, pageNum, pageSize } }),
  screenProduct: (id: number) => request.get<R<{ productId: number; productCode: string; productName: string }>>(`/engineering/printing/screen-products/${id}`),
  screenFilmCopies: (params: { keyword?: string; pageNum?: number; pageSize?: number }) =>
    request.get('/engineering/printing/screen-film-copies', { params }),

  // ===== P04 网框/网版（dev-20261125-013）=====
  listPrintFrames: (params: {
    keyword?: string
    status?: string
    plateStatus?: string
    emptyOnly?: boolean
    pageNum?: number
    pageSize?: number
  }) => request.get('/engineering/printing/frames', { params }),
  getPrintFrame: (id: number) => request.get(`/engineering/printing/frames/${id}`),
  createPrintFrame: (data: any) => request.post('/engineering/printing/frames', data),
  editPrintFrame: (id: number, data: any) =>
    request.put(`/engineering/printing/frames/${id}`, data),
  editPrintFrameRemark: (
    id: number,
    data: { requestId: string; expectedRevision: number; remark: string }
  ) => request.put(`/engineering/printing/frames/${id}/remark`, data),
  stretchPrintFrame: (id: number, data: any) =>
    request.post(`/engineering/printing/frames/${id}/stretch`, data),
  maintainPrintFrame: (id: number, data: any) =>
    request.post(`/engineering/printing/frames/${id}/maintain`, data),
  resumePrintFrame: (id: number, data: any) =>
    request.post(`/engineering/printing/frames/${id}/resume`, data),
  scrapPrintFrame: (id: number, data: any) =>
    request.post(`/engineering/printing/frames/${id}/scrap`, data),
  cleanPrintFrame: (id: number, data: any) =>
    request.post(`/engineering/printing/frames/${id}/clean`, data),
  getPrintPlate: (id: number) => request.get(`/engineering/printing/plates/${id}`),
  printPlateImpact: (id: number) => request.get(`/engineering/printing/plates/${id}/impact`),
  createPrintPlate: (data: any) => request.post('/engineering/printing/plates', data),
  releasePrintPlate: (id: number, data: any) =>
    request.post(`/engineering/printing/plates/${id}/release`, data),
  failPrintPlate: (id: number, data: any) =>
    request.post(`/engineering/printing/plates/${id}/fail`, data),
  washPrintPlate: (id: number, data: any) =>
    request.post(`/engineering/printing/plates/${id}/wash`, data),
  scrapPrintPlate: (id: number, data: any) =>
    request.post(`/engineering/printing/plates/${id}/scrap`, data),
}
