// src/enums/inventory/LocationEnum.ts
import { createEnum, createNamedEnum } from '../base'

/** 临时位类型值：走独立通道（名称≤20字、禁 |、编码 <仓库前缀>T-0001）。 */
export const TEMP_LOCATION_TYPE = 'temp'

/**
 * 库位类型枚举
 */
export const LocationTypeEnum = createEnum({
  items: [
    { value: 'normal', label: '普通库位', tagProps: { type: 'primary' } },
    { value: 'frozen', label: '冷冻库位', tagProps: { type: 'info' } },
    { value: 'flammable', label: '易燃库位', tagProps: { type: 'danger' } },
    { value: 'valuable', label: '贵重库位', tagProps: { type: 'warning' } },
    { value: TEMP_LOCATION_TYPE, label: '临时位', tagProps: { type: 'success' } },
  ],
  defaultTag: { type: 'info' },
})

/**
 * 库位状态枚举
 */
export const LocationStatusEnum = createNamedEnum({
  NORMAL: { value: '0', label: '正常', tagProps: { type: 'success' } },
  DISABLED: { value: '1', label: '停用', tagProps: { type: 'danger' } },
}, { type: 'info' })

/**
 * 库位相关枚举统一导出
 */
export const LocationEnum = {
  type: LocationTypeEnum,
  status: LocationStatusEnum,
}
