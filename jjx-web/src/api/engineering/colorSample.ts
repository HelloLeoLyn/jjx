import request from '@/utils/request'
import type { R } from '@/types'

/** 色卡字典项：色号 + 显示名 + 分组 + 屏幕色值（未设色为 null）。 */
export interface ColorSample {
  code: string
  label: string
  group?: string | null
  hex?: string | null
}

export interface ColorArchiveItem extends ColorSample {
  id: number
  active: boolean
}
export interface ColorArchiveInput {
  code: string
  label: string
  group: string
  hex: string
}
export const colorArchiveApi = {
  list: (params: { keyword?: string; active?: boolean; pageNum: number; pageSize: number }) =>
    request.get<R<{ records: ColorArchiveItem[]; total: number }>>(
      '/engineering/printing/color-archive',
      { params }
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
