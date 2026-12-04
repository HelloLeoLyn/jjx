import request from '@/utils/request'
import type { AxiosPromise } from 'axios'
import type { ArtworkCommand, ArtworkDerivationCommand, FilmRequestCommand } from '@/types/engineering/printingArtwork'

// 菲林/薄膜管理API（对接 /engineering/films）
export interface EngineeringFilm {
  filmId?: number
  filmCode?: string
  filmName?: string
  filmType?: string
  filmTypeName?: string
  productId?: number
  productCode?: string
  productName?: string
  version?: string
  isCurrent?: number
  isCurrentName?: string
  parentFilmId?: number
  filmSize?: string
  filmThickness?: number
  filmMaterial?: string
  color?: string
  technicalSpec?: string
  designNotes?: string
  fileId?: number
  filePath?: string
  fileName?: string
  processId?: number
  processCode?: string
  approveStatus?: number
  approveStatusName?: string
  approverName?: string
  designerId?: number
  designerName?: string
  designTime?: string
  isReleased?: number
  releaseTime?: string
  remark?: string
  status?: number
  statusName?: string
  createTime?: string
}

export interface FilmQueryParams {
  productId?: number | null
  filmType?: string
  approveStatus?: number
  keyword?: string
}

export const filmApi = {
  // 根据产品ID获取菲林列表
  getByProductId(productId: number): AxiosPromise<EngineeringFilm[]> {
    return request.get(`/engineering/films/product/${productId}`)
  },

  // 全部菲林列表（总览页：产品/类型/审批状态/关键字过滤，产品可空）
  list(params: FilmQueryParams): AxiosPromise<EngineeringFilm[]> {
    return request.get('/engineering/films/page', { params })
  },

  // 获取菲林详情
  getById(filmId: number): AxiosPromise<EngineeringFilm> {
    return request.get(`/engineering/films/${filmId}`)
  },

  // 创建菲林
  create(data: Partial<EngineeringFilm>): AxiosPromise<EngineeringFilm> {
    return request.post('/engineering/films', data)
  },

  // 更新菲林
  update(filmId: number, data: Partial<EngineeringFilm>): AxiosPromise<EngineeringFilm> {
    return request.put(`/engineering/films/${filmId}`, data)
  },

  // 删除菲林
  remove(filmId: number): AxiosPromise<void> {
    return request.delete(`/engineering/films/${filmId}`)
  },

  // 提交审批
  submitApprove(filmId: number): AxiosPromise<void> {
    return request.post(`/engineering/films/${filmId}/submit`)
  },

  // 审批通过
  approve(filmId: number): AxiosPromise<void> {
    return request.put(`/engineering/films/${filmId}/approve`)
  },

  // 审批驳回
  reject(filmId: number, remark: string): AxiosPromise<void> {
    return request.put(`/engineering/films/${filmId}/reject`, null, { params: { remark } })
  },

  // 创建新版本
  newVersion(filmId: number, newVersion?: string, changeLog?: string): AxiosPromise<EngineeringFilm> {
    return request.post(`/engineering/films/${filmId}/new-version`, null, {
      params: { newVersion, changeLog },
    })
  },

  // 设为当前版本
  setCurrent(filmId: number): AxiosPromise<void> {
    return request.put(`/engineering/films/${filmId}/set-current`)
  },

  // 下发生产
  release(filmId: number): AxiosPromise<void> {
    return request.put(`/engineering/films/${filmId}/release`)
  },
}

/** P06 图案/版本/底片（新模型，dev-20261125-012） */
export const printingArtworkApi = {
  list: (params: { keyword?: string; family?: string; status?: string; latestStatus?: string; withoutVersion?: boolean; pendingOnly?: boolean; overdueOnly?: boolean; pageNum?: number; pageSize?: number }) =>
    request.get('/engineering/printing/artworks', { params }),
  detail: (id: number) => request.get(`/engineering/printing/artworks/${id}`),
  artworkIdForVersion: (id:number) => request.get(`/engineering/printing/versions/${id}/artwork-id`),
  create: (data: any) => request.post('/engineering/printing/artworks', data),
  createWithInitialVersion: (data: ArtworkCommand) =>
    request.post('/engineering/printing/artworks/with-initial-version', data),
  edit: (id: number, data: any) => request.put(`/engineering/printing/artworks/${id}`, data),
  createVersion: (id: number, data: any) => request.post(`/engineering/printing/artworks/${id}/versions`, data),
  nextVersion: (id: number) => request.get(`/engineering/printing/artworks/${id}/next-version`),
  revise: (id: number, data: ArtworkDerivationCommand) => request.post(`/engineering/printing/versions/${id}/revisions`, data),
  copy: (id: number, data: ArtworkDerivationCommand) => request.post(`/engineering/printing/versions/${id}/copies`, data),
  editVersion: (id: number, data: any) => request.put(`/engineering/printing/versions/${id}`, data),
  submit: (id: number, data: any) => request.post(`/engineering/printing/versions/${id}/submit`, data),
  approve: (id: number, data: any) => request.post(`/engineering/printing/versions/${id}/approve`, data),
  reject: (id: number, data: any) => request.post(`/engineering/printing/versions/${id}/reject`, data),
  release: (id: number, data: any) => request.post(`/engineering/printing/versions/${id}/release`, data),
  activate: (id: number, data: any) => request.post(`/engineering/printing/versions/${id}/activate`, data),
  disable: (id: number, data: any) => request.post(`/engineering/printing/versions/${id}/disable`, data),
  listRequests: (artworkId: number) => request.get(`/engineering/printing/artworks/${artworkId}/film-requests`),
  requestContext: (id:number) => request.get(`/engineering/printing/film-requests/${id}/context`),
  applyFilmRequest: (filmId: number, data: FilmRequestCommand) => request.post(`/engineering/printing/film-layouts/${filmId}/film-requests`, data),
  receiveFilmRequest: (requestId: number, data: FilmRequestCommand) => request.post(`/engineering/printing/film-requests/${requestId}/receipts`, data),
  archiveFilm: (filmId: number, data: any) => request.post(`/engineering/printing/films/${filmId}/archive`, data),
  destroyFilm: (filmId: number, data: any) => request.post(`/engineering/printing/films/${filmId}/destroy`, data),
  impact: (versionId: number) => request.get(`/engineering/printing/versions/${versionId}/impact`),
}

/** 菲林号（拼版）与拆片（dev-20261201-005 后端接口） */
export const filmLayoutApi = {
  list: (params: { keyword?: string; status?: string; artworkId?: number }) =>
    request.get('/engineering/printing/film-layouts', { params }),
  detail: (filmId: number) => request.get(`/engineering/printing/film-layouts/${filmId}`),
  copyPatterns: (filmId: number) => request.get(`/engineering/printing/film-copies/${filmId}/patterns`),
  create: (data: { name?: string; remark?: string; artworkIds: number[] }) =>
    request.post('/engineering/printing/film-layouts', data),
  // 编辑拼版（dev-20261201-021）：expectedRevision 与 print_film.lock_version 比对，图案增减同步 print_film_pattern
  update: (
    filmId: number,
    data: { name?: string; remark?: string; artworkIds: number[]; expectedRevision: number },
  ) => request.put(`/engineering/printing/film-layouts/${filmId}`, data),
  split: (
    filmId: number,
    data: {
      expectedRevision: number
      children: { filmNo?: string; location?: string; size?: string; artworkIds: number[] }[]
    },
  ) => request.post(`/engineering/printing/film-copies/${filmId}/split`, data),
}

/** 网版多图案与开工找版（dev-20261201-006 后端接口） */
export const screenPlatePatternApi = {
  patterns: (plateId: number) => request.get(`/engineering/printing/screen-plates/${plateId}/patterns`),
  attach: (plateId: number, artworkIds: number[]) =>
    request.post(`/engineering/printing/screen-plates/${plateId}/patterns`, { artworkIds }),
  usable: (params: { artworkId: number; mesh?: number; printSide?: string }) =>
    request.get('/engineering/printing/screen-plates/usable', { params }),
}

/** 局部操作记录（dev-20261129-007 后端接口） */
export const printingHistoryApi = {
  list: (params: { resourceType: string; resourceId: number; pageNum?: number; pageSize?: number }) =>
    request.get('/engineering/printing/resource-history', { params }),
}

/** 印刷三对象模型（dev-20261202-003）：档案/样式/实体片/出片申请 */
export const filmModelApi = {
  filmPlates: (params: { filmId: number; filmStyleJson: string; requirements?: string }) => request.get('/engineering/printing/film-plates', { params }),
  copyEngineering: (copyId: number) => request.get(`/engineering/printing/film-copies/${copyId}/engineering`),
  films: (params: { keyword?: string; status?: string; pageNum?: number; pageSize?: number }) =>
    request.get('/engineering/printing/films', { params }),
  filmDetail: (filmId: number) => request.get(`/engineering/printing/films/${filmId}`),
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
  activateStyle: (styleId: number, data: { expectedRevision: number; reason: string }) => request.post(`/engineering/printing/styles/${styleId}/activate`, data),
  disableStyle: (styleId: number) => request.post(`/engineering/printing/styles/${styleId}/disable`),
  copies: (params: { keyword?: string; status?: string; filmId?: number; pageNum?: number; pageSize?: number }) =>
    request.get('/engineering/printing/film-copies', { params }),
}
