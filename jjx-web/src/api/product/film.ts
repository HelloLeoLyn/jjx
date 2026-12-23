import request from '@/utils/request'
import type { R } from '@/types'
import type { LocationLeafOption } from '@/types/inventory/location'

/** 新建菲林按色号带出的历史油墨（只读；任务码 dev-20261208-125）。 */
export interface FilmInkHistoryItem {
  batchId: number
  tankNo: string
  inkNo: string
  usedAt: string
}

/** 网版实际覆盖色版（来源快照 styles[]，dev-20261208-149）。 */
export interface FilmPlateSourceStyle {
  styleId: number
  styleNo: string
  name?: string
  colorNo?: string
  inkColor?: string
  productId?: number
  /** 拼版片来源（dev-20261208-163）：一行一个来源版本，拼版片没有统一的 filmVersionNo。 */
  versionNo?: number
}

/** 网版来源：一张版可含多张实体底片，各自记录本次实际覆盖色版。 */
export interface FilmPlateSource {
  copyId: number
  copyNo: string
  filmId?: number
  filmNo?: string
  filmName?: string
  filmVersionId?: number
  filmVersionNo?: number
  productId?: number
  /** 拼版片来源（dev-20261208-160）：filmId 为空，来源是拼版号 + 各行自己的版本。 */
  impositionId?: number
  impositionNo?: string
  impositionName?: string
  styles: FilmPlateSourceStyle[]
}

/** 拼版行（dev-20261208-160）：色版行 + 来源版本 + 版面位置。 */
export interface FilmImpositionLine {
  lineId: number
  impositionId: number
  styleId: number
  filmVersionId: number
  versionNo: number
  x: number
  y: number
  rotation: number
  sortNo: number
  styleNo?: string | null
  name?: string | null
  colorNo?: string | null
  printOptions?: string | null
  printSide?: string | null
  finish?: string | null
  mesh?: number | null
  styleStatus?: string | null
  productId?: number
  productCode?: string | null
  productName?: string | null
}

/** 拼版（GET /engineering/printing/film-impositions）：跨产品色版行 + 版面位置；出片按行冻结版本。 */
export interface FilmImpositionRow {
  impositionId: number
  impositionNo: string
  name?: string | null
  status: string
  revision: number
  remark?: string | null
  lineCount?: number
  productCount?: number
  productLabels?: string
  createBy?: string | null
  createTime?: string | null
  /** 拼版图附件ID（dev-20261209-001）；出片时写入实体片自己的 design_file_id。 */
  designFileId?: number | null
  /** 绑定拼版图时的版式指纹；与当前行重算值不一致即待更新。 */
  designFingerprint?: string | null
  /** NONE 无图 / STALE 待更新 / OK 已就绪，后端派生。 */
  designStatus?: string
  designPendingUpdate?: boolean
  /** 详情附带的图片元数据，只用于尺寸提示，不阻断。 */
  designName?: string | null
  designWidth?: number | null
  designHeight?: number | null
  designContentType?: string | null
  lines?: FilmImpositionLine[]
  products?: { productId: number; productCode: string; productName: string }[]
}

/** 网版当前真实生产占用（open print_use_segment），工单/工序只读展示。 */
export interface FilmPlateProductionUse {
  segmentId?: number | null
  executionId?: number | null
  orderId?: number | null
  orderNo?: string | null
  processName?: string | null
  processOrder?: number | null
  startTime?: string | null
  operatorName?: string | null
}

/** 网版当前进行中的打样占用（sales_sample_process.status=进行中）。 */
export interface FilmPlateSampleUse {
  processId?: number | null
  orderId?: number | null
  orderNo?: string | null
  roundNo?: number | null
  processName?: string | null
  startTime?: string | null
}

/** 后端独立读模型汇总的网版占用与异常，前端仅展示。 */
export interface FilmPlateUsage {
  state: 'IDLE' | 'IN_USE' | 'UNKNOWN'
  production: FilmPlateProductionUse[]
  samples: FilmPlateSampleUse[]
  anomalies: string[]
}

/** 实体网版行（GET /engineering/printing/plates）：来源身份在 sources_json，新模型 version_id 为空。 */
export interface FilmPlateRow {
  sourceProducts?: { productId: number; productCode: string; productName: string }[]
  sharedProducts?: { productId: number; productCode: string; productName: string }[]
  sharedStyles?: FilmStyleIdentity[]
  plateId: number
  plateNo: string
  frameId: number
  frameNo?: string
  stretchId?: number
  position?: string
  status: string
  sourcesJson?: string | null
  releasedBy?: string | null
  releasedTime?: string | null
  washedTime?: string | null
  endReason?: string | null
  revision: number
  createBy?: string | null
  createTime?: string | null
  /** 实际占用由后端读模型批量汇总；缺失时页面按“占用未记录”展示，不伪装空闲。 */
  usage?: FilmPlateUsage | null
}

/** 解析网版来源快照；格式异常时返回空数组，页面按「来源缺失」展示，不伪造覆盖。 */
export function parseFilmPlateSources(row: { sourcesJson?: string | null } | null | undefined): FilmPlateSource[] {
  if (!row?.sourcesJson) return []
  try {
    const parsed = JSON.parse(row.sourcesJson)
    if (!Array.isArray(parsed)) return []
    return parsed
      .filter((item: any) => item && Number(item.copyId) > 0)
      .map((item: any) => ({
        copyId: Number(item.copyId),
        copyNo: String(item.copyNo || ''),
        filmId: item.filmId != null ? Number(item.filmId) : undefined,
        filmNo: item.filmNo != null ? String(item.filmNo) : undefined,
        filmName: item.filmName != null ? String(item.filmName) : undefined,
        filmVersionId: item.filmVersionId != null ? Number(item.filmVersionId) : undefined,
        filmVersionNo: item.filmVersionNo != null ? Number(item.filmVersionNo) : undefined,
        productId: item.productId != null ? Number(item.productId) : undefined,
        impositionId: item.impositionId != null ? Number(item.impositionId) : undefined,
        impositionNo: item.impositionNo != null ? String(item.impositionNo) : undefined,
        impositionName: item.impositionName != null ? String(item.impositionName) : undefined,
        styles: Array.isArray(item.styles)
          ? item.styles
              .filter((style: any) => Number(style?.styleId) > 0)
              .map((style: any) => ({
                styleId: Number(style.styleId),
                styleNo: String(style.styleNo || ''),
                name: style.name ?? undefined,
                colorNo: style.colorNo ?? undefined,
                inkColor: style.inkColor ?? undefined,
                productId: style.productId != null ? Number(style.productId) : undefined,
                versionNo: style.versionNo != null ? Number(style.versionNo) : undefined,
              }))
          : [],
      }))
  } catch {
    return []
  }
}

/** 出片申请产品菲林规范行（GET /engineering/printing/products/film-specs，dev-20261222-013）。 */
export interface FilmIssueProductSpec {
  productId: number
  productCode: string
  productName: string
  machineModel?: string | null
  hasArchive: boolean
  currentVersionId?: number | null
  currentVersionNo?: number | null
  styleCount: number
  /** 去重的实体底片张数，含共版可用底片。 */
  availableCopyCount: number
  /** 已被可用底片覆盖的当前有效色版数，含共版覆盖，每个色版只计一次。 */
  coveredStyleCount: number
  hasAvailableCopy: boolean
  issueState: string
}

/** 出片申请产品菲林规范分页结果。 */
export interface FilmIssueProductSpecPage {
  records: FilmIssueProductSpec[]
  total: number
  pageNum: number
  pageSize: number
}

/** 色版底片情况：本行和共版计数互斥，待出片/待回片不计可用。 */
export interface FilmStyleCopySummary {
  availableCopyCount: number
  directCopyCount: number
  sharedCopyCount: number
  pendingIssueCount: number
  pendingReceiveCount: number
  availability: string
}

/** 色版库挑选行（GET /engineering/printing/film-style-library，任务码 dev-20261209-011）。 */
export interface FilmStyleLibraryRow {
  styleId: number
  styleNo: string
  copySummary?: FilmStyleCopySummary | null
  name?: string | null
  colorNo?: string | null
  inkNo?: string | null
  printOptions?: string | null
  printSide?: string | null
  finish?: string | null
  mesh?: number | null
  /** 真实状态：DRAFT / ACTIVE / DISABLED / VOID（StyleStatusEnum）。 */
  status: string
  imageFileId?: number | null
  productId?: number | null
  productCode?: string | null
  productName?: string | null
  /** 来源产品存在未定版草稿改动：true=变更中，false=已生效。 */
  draftChanged?: boolean
  /** 工艺路线选择时由既有 route-film-styles 读模型补齐，提交时仍由后端冻结。 */
  effectiveVersionId?: number | null
  effectiveVersionNo?: number | null
  filmId?: number | null
  filmNo?: string | null
  filmName?: string | null
  designFileId?: number | null
}

/** 色版库分页结果。 */
export interface FilmStyleLibraryPage {
  records: FilmStyleLibraryRow[]
  total: number
  pageNum: number
  pageSize: number
}

/** 共版成员与资源来源身份；由现有色版和产品主数据只读组装。 */
export interface FilmStyleIdentity {
  styleId: number
  styleNo: string
  name?: string | null
  productId?: number | null
  productCode?: string | null
  productName?: string | null
}

export interface FilmStyleDetailView {
  style: FilmStyleLibraryRow & { availableCopyCount: number; availablePlateCount: number }
  /** 只含同组其他成员；当前色版不重复列入。 */
  members: FilmStyleIdentity[]
  latestVersionNo: number | null
}

/** 色版详情的只读资源页：total为全部数量，availableCount沿用台账可用规则。 */
export interface FilmStyleResourcePage {
  records: { id: number; no: string; status: string; location?: string; locationId?: number; locationCode?: string; locationName?: string; slotNo?: number | null; position?: string; sources?: FilmStyleIdentity[] }[]
  total: number
  availableCount: number
  pageNum: number
  pageSize: number
}

export interface FilmStyleCoPlateResult {
  styleId: number
  coPlateGroupId: number | null
  coPlateLabel?: string | null
  memberStyleIds?: number[]
}

/** 菲林档案、样式与实体底片 API。 */
export const filmModelApi = {
  styleDetailView: (styleId: number) =>
    request.get<R<FilmStyleDetailView>>(`/engineering/printing/styles/${styleId}/detail`),
  styleResources: (styleId: number, kind: 'COPY' | 'PLATE', pageNum = 1, pageSize = 10) =>
    request.get<R<FilmStyleResourcePage>>(`/engineering/printing/styles/${styleId}/resources`, { params: { kind, pageNum, pageSize } }),
  /** 手工共版：选择已有色版；targetStyleId=null 解除。 */
  setCoPlate: (styleId: number, targetStyleId: number | null) =>
    request.put<R<FilmStyleCoPlateResult>>(`/engineering/printing/styles/${styleId}/co-plate`, { targetStyleId }),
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
  /** 出片申请产品菲林规范分页：产品编码/机种号搜索、全部/未出片筛选，每页默认5条（dev-20261222-013）。 */
  issueProductSpecs: (params: { keyword?: string; issueState?: string; pageNum?: number; pageSize?: number }) =>
    request.get<R<FilmIssueProductSpecPage>>('/engineering/printing/products/film-specs', { params }),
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
    styles?: { styleId?: number; name?: string; colorNo?: string; inkNo?: string; inkMaterialId?: number; printOptions?: string | null; printSide?: string; finish?: string; mesh?: number; imageFileId?: number }[]
    childFilmIds?: number[]
  }) => request.post('/engineering/printing/films', data),
  updateFilm: (
    filmId: number,
    data: {
      name?: string
      designFileId?: number | null
      styles?: { styleId?: number; name?: string; colorNo?: string; inkNo?: string; inkMaterialId?: number; printOptions?: string | null; printSide?: string; finish?: string; mesh?: number; imageFileId?: number }[]
      expectedRevision: number
    },
  ) => request.put(`/engineering/printing/films/${filmId}`, data),
  issue: (filmId: number, data: { quantity: number; unit?: string; dueDate?: string; remark?: string; operationId: string }) =>
    request.post(`/engineering/printing/films/${filmId}/requests`, data),
  /**
   * 出片申请（dev-20261209-013）：多产品多行 + 可选本次底片图，只生成「待出片」记录，
   * 不生成可用底片；出片、回片由行操作分别登记。
   */
  applyIssue: (formData: FormData) =>
    request.post('/engineering/printing/film-copies/issue', formData, {
      headers: { 'Content-Type': 'multipart/form-data' },
      timeout: 180000,
    }),
  /** 出片登记（dev-20261209-013）：纯登记动作，待出片 → 待回片。 */
  issueCopy: (copyId: number, data: { expectedRevision: number; operationId: string }) =>
    request.post(`/engineering/printing/film-copies/${copyId}/issue`, data),
  /** 菲林片最近使用存放位置（任务码 dev-20261212-008）：自由文本候选，最近使用倒序，后端最多 20 条 */
  copyLocations: () => request.get<R<string[]>>('/engineering/printing/film-copies/locations'),
  /** 菲林库位选择器使用的菲林仓ID（WH-FLM，dev-20261216-031） */
  filmLocationWarehouse: () => request.get<R<number>>('/engineering/printing/film-copies/location-warehouse'),
  /** 菲林库位选择器：WH-FLM 启用末级位远程搜索（dev-20261216-031） */
  filmLocationLeaves: (keyword = '', limit = 50) =>
    request.get<R<LocationLeafOption[]>>('/engineering/printing/film-copies/location-leaves', {
      params: { keyword: keyword || undefined, limit },
    }),
  /** 菲林库位选择器：已选库位回显（仅 WH-FLM 内，dev-20261216-031） */
  filmLocationLeaf: (locationId: number) =>
    request.get<R<LocationLeafOption>>(`/engineering/printing/film-copies/location-leaves/${locationId}`),
  /** 单张回片登记（dev-20261209-013）：待回片 → 可用；字段与 005 回片一致。 */
  receiveCopy: (
    copyId: number,
    data: {
      copyNo?: string
      /** 标准库位ID（仅 WH-FLM 启用末级位，dev-20261216-031） */
      locationId?: number
      /** 小格号 1-99，空=整个大格 */
      slotNo?: number | null
      size?: string
      material?: string
      thicknessMm?: number
      expectedRevision: number
      operationId: string
    },
  ) => request.post(`/engineering/printing/film-copies/${copyId}/receipt`, data),
  /** 按菲林版本与所选样式出片：版本身份写入实体片来源（dev-20261207-005）。 */
  issueVersion: (
    filmId: number,
    versionId: number,
    data: { quantity: number; unit?: string; dueDate?: string; remark?: string; styleIds: number[]; operationId: string; force?: boolean; forceReason?: string },
  ) => request.post(`/engineering/printing/films/${filmId}/film-versions/${versionId}/requests`, data),
  /** 某档案的可出片版本列表；样式由版本详情读取。 */
  versionsByFilm: (filmId: number) => request.get(`/engineering/printing/films/${filmId}/film-versions`),
  /** 色版行操作记录（启用/停用/作废/编辑），只读单表查询（dev-20261208-154）。 */
  styleHistory: (styleId: number, pageNum = 1, pageSize = 20) =>
    request.get(`/engineering/printing/resource-history`, {
      params: { resourceType: 'STYLE', resourceId: styleId, pageNum, pageSize },
    }),
  /** 拼版分页（dev-20261208-160）：status=ACTIVE 供出片候选；productId 供追溯筛覆盖该产品的拼版。 */
  impositions: (params: { keyword?: string; status?: string; productId?: number; pageNum?: number; pageSize?: number }) =>
    request.get('/engineering/printing/film-impositions', { params }),
  /** 拼版详情：头 + 行（产品色版行、来源版本、版面位置）。 */
  impositionDetail: (impositionId: number) => request.get(`/engineering/printing/film-impositions/${impositionId}`),
  /** 新建拼版：一次落拼版号 IM-YYMM-#### 与全部行。 */
  createImposition: (data: {
    name?: string
    remark?: string
    lines: { styleId: number; filmVersionId: number; x?: number; y?: number; rotation?: number; sortNo?: number }[]
  }) => request.post('/engineering/printing/film-impositions', data),
  /** 编辑拼版：整体替换行；已出片快照不受影响。 */
  updateImposition: (
    impositionId: number,
    data: {
      name?: string
      remark?: string
      expectedRevision: number
      lines: { styleId: number; filmVersionId: number; x?: number; y?: number; rotation?: number; sortNo?: number }[]
    },
  ) => request.put(`/engineering/printing/film-impositions/${impositionId}`, data),
  /** 拼版启停：target = ACTIVE / DISABLED，停用后不能再出片。 */
  changeImpositionStatus: (impositionId: number, data: { target: string; expectedRevision: number; reason?: string }) =>
    request.post(`/engineering/printing/film-impositions/${impositionId}/status`, data),
  /**
   * 绑定/更换拼版图（dev-20261209-001）：文件先经 /system/attachment/upload 上传
   * （bizType=film_imposition、bizId=拼版ID），这里只传附件ID；后端记录当前版式指纹，换图不覆盖旧图。
   */
  bindImpositionDesign: (
    impositionId: number,
    data: { attachmentId: number; expectedRevision?: number; reason?: string },
  ) => request.post(`/engineering/printing/film-impositions/${impositionId}/design`, data),
  /** 按拼版出片：一次生成 quantity 张，每张覆盖拼版全部行，每行按自己的版本冻结（dev-20261208-160）。 */
  issueImposition: (
    impositionId: number,
    data: { quantity: number; unit?: string; dueDate?: string; remark?: string; operationId: string; force?: boolean; forceReason?: string },
  ) => request.post(`/engineering/printing/film-impositions/${impositionId}/requests`, data),
  receive: (
    filmId: number,
    requestId: number,
    data: { operationId: string; copies: { copyId: number; expectedRevision: number; copyNo?: string; location?: string; size?: string; material?: string; thicknessMm?: number }[] },
  ) => request.post(`/engineering/printing/films/${filmId}/requests/${requestId}/receipts`, data),
  /** 老入口（按档案拆片）：仍保留，后端已收敛为实物层拆分。 */
  split: (
    filmId: number,
    copyId: number,
    data: { operationId: string; expectedRevision: number; children: { name?: string; designFileId: number; designSource?: string; styleIds: number[] }[] },
  ) => request.post(`/engineering/printing/films/${filmId}/copies/${copyId}/split`, data),
  /**
   * 实物层拆片（dev-20261209-002）：不依赖 film_id，拼版片也可拆；
   * 子片图可用 designImage（data URL）内嵌裁剪/上传结果，无图也允许。
   */
  splitPhysical: (
    copyId: number,
    data: {
      operationId: string
      expectedRevision: number
      children: { name?: string; designImage?: string; designSource?: string; styleIds: number[] }[]
    },
  ) => request.post(`/engineering/printing/film-copies/${copyId}/split`, data),
  pendingCopies: (filmId: number, requestId: number) => request.get(`/engineering/printing/films/${filmId}/requests/${requestId}/pending-copies`),
  copyTimeline: (copyId: number) => request.get(`/engineering/printing/film-copies/${copyId}/timeline`),
  copyAction: (copyId: number, data: { action: string; expectedRevision: number; reason: string; operationId: string }) => request.post(`/engineering/printing/film-copies/${copyId}/actions`, data),
  updateCopyMetadata: (copyId: number, data: { location?: string; size?: string; material?: string; thicknessMm?: number | null; expectedRevision: number; reason: string; operationId: string }) =>
    request.put(`/engineering/printing/film-copies/${copyId}/metadata`, data),
  /** 拆片子片换图（dev-20261209-003）：附件先按 bizType=film_copy 上传，换图保留旧图并记履历。 */
  bindCopyDesign: (
    copyId: number,
    data: { attachmentId: number; designSource?: string; expectedRevision?: number; reason?: string },
  ) => request.post(`/engineering/printing/film-copies/${copyId}/design`, data),
  styles: (params: { keyword?: string; pageNum?: number; pageSize?: number }) =>
    request.get('/engineering/printing/styles', { params }),
  /** 色版库挑选：按色版号/名称/色号/产品分页查色版行，带真实状态与草稿改动标记；productId 可选，按机种过滤时不传即跨产品（dev-20261209-011 / dev-20261218-012）。 */
  styleLibrary: (params: { keyword?: string; productId?: number; pageNum?: number; pageSize?: number }) =>
    request.get<R<FilmStyleLibraryPage>>('/engineering/printing/film-style-library', { params }),
  /** 工艺路线印刷行选择器：仅本产品 ACTIVE、至少发布过的色版行，带生效版本 Vn（dev-20261208-151）。 */
  routeFilmStyles: (params: { productId?: number | null; keyword?: string; pageNum?: number; pageSize?: number }) =>
    request.get('/engineering/printing/route-film-styles', { params }),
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
    printOptions?: string | null
    printSide?: string
    finish?: string
    mesh?: number
  }) => request.post('/engineering/printing/styles', data),
  updateStyle: (
    styleId: number,
    data: { name?: string; imageFileId?: number; productId?: number; filmIds?: number[]; colorNo?: string; inkNo?: string; inkMaterialId?: number; printOptions?: string | null; printSide?: string; finish?: string; mesh?: number; status?: string; expectedRevision?: number; clearImage?: boolean },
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
  copies: (params: { keyword?: string; status?: string; productId?: number; filmId?: number; impositionId?: number; pageNum?: number; pageSize?: number }) =>
    request.get('/engineering/printing/film-copies', { params }),
  /** 实体网版列表（任务码 dev-20261208-149）：film-center 只读分页；任务015支持当前/历史范围。 */
  plates: (params: { keyword?: string; status?: string; productId?: number; scope?: 'CURRENT' | 'HISTORY'; pageNum?: number; pageSize?: number }) =>
    request.get('/engineering/printing/plates', { params }),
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
  /** 草稿定版预检：只读返回是否可发布、草稿修订号与新增/修改/移除摘要。 */
  publishPrecheck: (productId: number) =>
    request.get(`/engineering/printing/products/${productId}/film-master/draft/publish-precheck`),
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

/**
 * 读取来源色版图案并转成 dataURL（任务码 dev-20261209-011）：复制到当前产品时按现有上传链路重新上传，
 * 不共享来源 imageFileId（附件归属来源色版行）。读取失败返回空串，由调用方提示手动上传。
 */
export async function loadStyleImage(imageFileId?: number | null): Promise<string> {
  if (!imageFileId) return ''
  const blob = await request.get<Blob>(`/system/attachment/download/${Number(imageFileId)}`, { responseType: 'blob' })
  if (!(blob instanceof Blob)) return ''
  return new Promise<string>((resolve, reject) => {
    const reader = new FileReader()
    reader.onload = () => resolve(String(reader.result || ''))
    reader.onerror = () => reject(new Error('色版图案读取失败'))
    reader.readAsDataURL(blob)
  })
}
