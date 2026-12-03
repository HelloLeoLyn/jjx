import request from '@/utils/request'
import type { R } from '@/types'

/** 色卡字典项：色号 + 显示名 + 分组 + 屏幕色值（未设色为 null）。 */
export interface ColorSample {
  code: string
  label: string
  group?: string | null
  hex?: string | null
}

export const colorSampleApi = {
  list: (params: { keyword?: string; limit?: number }) =>
    request.get<R<ColorSample[]>>('/engineering/printing/color-samples', { params }),
}
