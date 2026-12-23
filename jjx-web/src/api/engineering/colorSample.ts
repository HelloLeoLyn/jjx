import request from '@/utils/request'
import type { R } from '@/types'

/** 参考色卡口径固定的三套色卡；手工色号也允许填写其它色卡名。 */
export const COLOR_BOOKS = ['PANTONE C', 'PANTONE U', 'RAL Classic'] as const

/** 色号档案来源：参考色卡导入与手工建档。 */
export const COLOR_SOURCES = [
  { value: 'MANUAL', label: '手工' },
  { value: 'REFERENCE', label: '参考色卡' },
] as const

/** 色卡字典项：色号 + 显示名 + 色组（多选，无主辅之分）+ 屏幕色值（未设色为 null）+ 色卡/来源。 */
export interface ColorSample {
  code: string
  label: string
  groups?: string[]
  hex?: string | null
  book?: string | null
  source?: string | null
}

export interface ColorArchiveItem extends ColorSample {
  id: number
  active: boolean
}
export interface ColorArchiveInput {
  code: string
  label?: string
  groups: string[]
  hex: string
  book?: string
  source?: string
}
export { UNGROUPED_COLOR_GROUP } from '@/utils/colorGroup'

export const colorArchiveApi = {
  list: (params: {
    keyword?: string
    active?: boolean
    book?: string
    groups?: string[]
    ungrouped?: boolean
    pageNum: number
    pageSize: number
  }) =>
    request.get<R<{ records: ColorArchiveItem[]; total: number; groups: string[] }>>(
      '/engineering/printing/color-archive',
      { params, paramsSerializer: { indexes: null } }
    ),
  create: (data: ColorArchiveInput) => request.post('/engineering/printing/color-archive', data),
  update: (id: number, data: ColorArchiveInput) =>
    request.put(`/engineering/printing/color-archive/${id}`, data),
  active: (id: number, active: boolean) =>
    request.put(`/engineering/printing/color-archive/${id}/status`, { active }),
}

export const colorSampleApi = {
  list: (params: { keyword?: string; limit?: number }) =>
    request.get<R<ColorSample[]>>('/engineering/printing/color-samples', { params }),
}
