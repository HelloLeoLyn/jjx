import request from '@/utils/request'
import type { R } from '@/types'

/** 新建菲林按色号带出的历史油墨（只读；任务码 dev-20261208-125）。 */
export interface FilmInkHistoryItem {
  batchId: number
  tankNo: string
  inkNo: string
  usedAt: string
}

/** 菲林档案、样式与实体底片 API。 */
export const filmModelApi = {
  filmPlates: (params: { filmId: number; filmStyleJson: string; requirements?: string }) => request.get('/engineering/printing/film-plates', { params }),
  /** 色号历史油墨：精确匹配，最多 5 条；无记录返回空数组。 */
  inkHistory: (colorNo: string) => request.get<R<FilmInkHistoryItem[]>>('/engineering/printing/film-ink-history', { params: { colorNo } }),
  copyEngineering: (copyId: number) => request.get(`/engineering/printing/film-copies/${copyId}/engineering`),
  films: (params: { keyword?: string; status?: string; pageNum?: number; pageSize?: number }) =>
    request.get('/engineering/printing/films', { params }),
  filmDetail: (filmId: number) => request.get(`/engineering/printing/films/${filmId}`),
  /** 新建档案（设计图 + 样式图片同一请求、同一事务，失败整单回滚）——dev-20261205-003。 */
  createFilmWithFiles: (formData: FormData) =>
    request.post('/engineering/printing/films/with-files', formData, {
      headers: { 'Content-Type': 'multipart/form-data' },
      timeout: 180000,
    }),
  /** 打开草稿：有草稿返回，否则按最新发布版复制一份 DRAFT（dev-20261208-137）。 */
  ensureDraft: (productId: number) => request.post(`/engineering/printing/products/${productId}/film-master/draft`),
  draftDetail: (productId: number) => request.get(`/engineering/printing/products/${productId}/film-master/draft`),
  /** 草稿全量保存（multipart）；版本号不变。 */
  saveDraft: (productId: number, formData: FormData) =>
    request.put(`/engineering/printing/products/${productId}/film-master/draft`, formData, {
      headers: { 'Content-Type': 'multipart/form-data' }, timeout: 180000,
    }),
  publishDraft: (productId: number, data: { expectedRevision: number }) =>
    request.post(`/engineering/printing/products/${productId}/film-master/draft/publish`, data),
  discardDraft: (productId: number) =>
    request.delete(`/engineering/printing/products/${productId}/film-master/draft`),
  /** 产品菲林台账：只读返回主档/当前版本/色版行与可用片版统计（dev-20261208-130）。 */
  productFilmLedger: (productId: number) =>
    request.get(`/engineering/printing/products/${productId}/film-ledger`),
  /** 已建档产品ID批量查询（dev-20261208-134）：新建菲林候选过滤，不逐产品请求。 */
  archivedProductIds: () => request.get<R<number[]>>('/engineering/printing/films/archive-product-ids'),
  /** 产品菲林聚合建单：一次提交落档案+主档+首版 V1+色版行+图案附件（dev-20261208-121）。 */
  createProductArchive: (formData: FormData) =>
    request.post('/engineering/printing/films/product-archive', formData, {
      headers: { 'Content-Type': 'multipart/form-data' },
      timeout: 180000,
    }),
  /** 已有规范增补色版行：新建行+图案，基于当前已发布版本建新版本并发布（dev-20261208-135）。 */
  appendStyleRow: (formData: FormData) =>
    request.post('/engineering/printing/films/product-archive/styles', formData, {
      headers: { 'Content-Type': 'multipart/form-data' },
      timeout: 180000,
    }),
  /** 删除无引用的档案；有引用后端退回 409 并提示改用停用。 */
  deleteFilm: (filmId: number, expectedRevision: number, reason?: string) =>
    request.delete(`/engineering/printing/films/${filmId}`, { params: { expectedRevision, reason } }),
  /** 启停档案：target = ACTIVE / DISABLED，原因可空但会留痕。 */
  changeFilmStatus: (filmId: number, data: { target: string; expectedRevision: number; reason?: string }) =>
    request.post(`/engineering/printing/films/${filmId}/status`, data),
  createFilm: (data: {
    filmNo?: string
    name?: string
    designFileId?: number | null
    styles?: { styleId?: number; name?: string; colorNo?: string; inkNo?: string; inkMaterialId?: number; printSide?: string; finish?: string; mesh?: number; imageFileId?: number }[]
    childFilmIds?: number[]
  }) => request.post('/engineering/printing/films', data),
  updateFilm: (
    filmId: number,
    data: {
      name?: string
      designFileId?: number | null
      styles?: { styleId?: number; name?: string; colorNo?: string; inkNo?: string; inkMaterialId?: number; printSide?: string; finish?: string; mesh?: number; imageFileId?: number }[]
      expectedRevision: number
    },
  ) => request.put(`/engineering/printing/films/${filmId}`, data),
  issue: (filmId: number, data: { quantity: number; unit?: string; dueDate?: string; remark?: string; operationId: string }) =>
    request.post(`/engineering/printing/films/${filmId}/requests`, data),
  /** 按菲林版本与所选样式出片：版本身份写入实体片来源（dev-20261207-005）。 */
  issueVersion: (
    filmId: number,
    versionId: number,
    data: { quantity: number; unit?: string; dueDate?: string; remark?: string; styleIds: number[]; operationId: string },
  ) => request.post(`/engineering/printing/films/${filmId}/film-versions/${versionId}/requests`, data),
  /** 某档案的可出片版本列表；样式由版本详情读取。 */
  versionsByFilm: (filmId: number) => request.get(`/engineering/printing/films/${filmId}/film-versions`),
  receive: (
    filmId: number,
    requestId: number,
    data: { operationId: string; copies: { copyId: number; expectedRevision: number; copyNo?: string; location?: string; size?: string; material?: string; thicknessMm?: number }[] },
  ) => request.post(`/engineering/printing/films/${filmId}/requests/${requestId}/receipts`, data),
  split: (
    filmId: number,
    copyId: number,
    data: { operationId: string; expectedRevision: number; children: { name?: string; designFileId: number; designSource?: string; styleIds: number[] }[] },
  ) => request.post(`/engineering/printing/films/${filmId}/copies/${copyId}/split`, data),
  pendingCopies: (filmId: number, requestId: number) => request.get(`/engineering/printing/films/${filmId}/requests/${requestId}/pending-copies`),
  copyTimeline: (copyId: number) => request.get(`/engineering/printing/film-copies/${copyId}/timeline`),
  copyAction: (copyId: number, data: { action: string; expectedRevision: number; reason: string; operationId: string }) => request.post(`/engineering/printing/film-copies/${copyId}/actions`, data),
  updateCopyMetadata: (copyId: number, data: { location?: string; size?: string; material?: string; thicknessMm?: number | null; expectedRevision: number; reason: string; operationId: string }) =>
    request.put(`/engineering/printing/film-copies/${copyId}/metadata`, data),
  styles: (params: { keyword?: string; pageNum?: number; pageSize?: number }) =>
    request.get('/engineering/printing/styles', { params }),
  // 印刷链选择器（任务码 dev-20261203-020）：一行 = 网版/菲林/样式，样式做主表分页
  styleChains: (params: { productId?: number | null; keyword?: string; pageNum?: number; pageSize?: number }) =>
    request.get('/engineering/printing/style-chains', { params }),
  // 待晒版汇总（任务码 dev-20261203-030）：当前已批准路线逐条重算缺口
  routePlateGaps: (params: { productId?: number | null; keyword?: string; pageNum?: number; pageSize?: number }) =>
    request.get('/engineering/printing/route-plate-gaps', { params }),
  disableImpact: (styleId: number) => request.get(`/engineering/printing/styles/${styleId}/disable-impact`),
  disableCandidates: (styleId: number, params: { type: string; objectId: number; keyword?: string; pageNum?: number; pageSize?: number; proposedTargetId?: number }) =>
    request.get(`/engineering/printing/styles/${styleId}/disable-impact/candidates`, { params }),
  applyDisableImpact: (styleId: number, data: { requestId: string; expectedRevision: number; reason: string; items: { type: string; id: number; action: string; rebindStyleId?: number }[] }) =>
    request.post(`/engineering/printing/styles/${styleId}/disable-impact`, data),
  createStyle: (data: {
    name: string
    imageFileId?: number
    productId?: number
    filmIds?: number[]
    colorNo?: string
    inkNo?: string
    inkMaterialId?: number
    printSide?: string
    finish?: string
    mesh?: number
  }) => request.post('/engineering/printing/styles', data),
  updateStyle: (
    styleId: number,
    data: { name?: string; imageFileId?: number; productId?: number; filmIds?: number[]; colorNo?: string; inkNo?: string; inkMaterialId?: number; printSide?: string; finish?: string; mesh?: number; status?: string; expectedRevision?: number; clearImage?: boolean },
  ) => request.put(`/engineering/printing/styles/${styleId}`, data),
  styleDetail: (styleId: number) => request.get(`/engineering/printing/styles/${styleId}`),
  styleEditable: (styleId: number) => request.get(`/engineering/printing/styles/${styleId}/editable`),
  deleteStyle: (styleId: number, expectedRevision: number) =>
    request.delete(`/engineering/printing/styles/${styleId}`, { params: { expectedRevision } }),
  /** 启用=定稿锁定；原因可选，留空时后端按「启用」记维护履历（dev-20261204-007）。 */
  activateStyle: (styleId: number, data: { expectedRevision: number; reason?: string }) => request.post(`/engineering/printing/styles/${styleId}/activate`, data),
  disableStyle: (styleId: number) => request.post(`/engineering/printing/styles/${styleId}/disable`),
  /** 作废色版行（dev-20261208-122）：终态不可逆，原因必填并进入维护履历。 */
  voidStyle: (styleId: number, data: { expectedRevision: number; reason: string }) =>
    request.post(`/engineering/printing/styles/${styleId}/void`, data),
  copies: (params: { keyword?: string; status?: string; filmId?: number; pageNum?: number; pageSize?: number }) =>
    request.get('/engineering/printing/film-copies', { params }),
}

/** 产品菲林版本协议（FilmVersionController，dev-20261207-003 契约；任务码 dev-20261207-009）。 */
export interface FilmVersionDraftPayload {
  sourceFilmId?: number | null
  styleIds: number[]
  expectedRevision: number
}

export const filmVersionApi = {
  /** 建主档：幂等，已存在时直接返回既有主档。 */
  createMaster: (productId: number) => request.post(`/engineering/printing/products/${productId}/film-master`),
  versions: (productId: number, params: { pageNum?: number; pageSize?: number }) =>
    request.get(`/engineering/printing/products/${productId}/film-master/versions`, { params }),
  detail: (productId: number, versionId: number) =>
    request.get(`/engineering/printing/products/${productId}/film-master/versions/${versionId}`),
  /** 新建草稿：expectedRevision 是主档 revision。 */
  createDraft: (productId: number, data: FilmVersionDraftPayload) =>
    request.post(`/engineering/printing/products/${productId}/film-master/versions`, data),
  /** 改草稿：expectedRevision 是版本 revision。 */
  updateDraft: (productId: number, versionId: number, data: FilmVersionDraftPayload) =>
    request.put(`/engineering/printing/products/${productId}/film-master/versions/${versionId}`, data),
  /** 发布：expectedRevision 是版本 revision；后端重算快照，样式或设计资料变化时拒绝。 */
  publish: (productId: number, versionId: number, data: { expectedRevision: number }) =>
    request.post(`/engineering/printing/products/${productId}/film-master/versions/${versionId}/publish`, data),
}
