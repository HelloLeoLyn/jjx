import request from '@/utils/request'
import type { R } from '@/types'
export interface FilmStyleProductOption {
  productId: number
  productCode: string
  productName: string
  machineModel?: string | null
}
/** 共版入口只读搜索已有色版来源产品；不按产品发布状态过滤。 */
export function searchFilmStyleProducts(keyword = '') {
  return request.get<R<FilmStyleProductOption[]>>('/engineering/printing/film-style-products', { params: { keyword, limit: 50 } })
}
