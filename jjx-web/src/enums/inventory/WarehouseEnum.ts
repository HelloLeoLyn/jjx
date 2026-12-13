// src/enums/inventory/WarehouseEnum.ts
import { createEnum } from '../base'

/**
 * 仓库类型枚举
 * 2026-12-13（dev-20261213-016）：补 raw原料/semi半成品/tool刀模·菲林·网版，与仓库码 WH-用途码 对应。
 */
export const WarehouseTypeEnum = createEnum({
  items: [
    { value: 'normal', label: '普通仓库', tagProps: { type: 'primary' } },
    { value: 'quality', label: '质检仓库', tagProps: { type: 'primary' } },
    { value: 'finished', label: '成品仓库', tagProps: { type: 'primary' } },
    { value: 'scrap', label: '废品仓库', tagProps: { type: 'primary' } },
    { value: 'raw', label: '原料仓库', tagProps: { type: 'primary' } },
    { value: 'semi', label: '半成品仓库', tagProps: { type: 'primary' } },
    { value: 'tool', label: '刀模/菲林/网版仓库', tagProps: { type: 'primary' } },
  ],
  defaultTag: { type: 'primary' },
})

/**
 * 仓库状态枚举
 */
export const WarehouseStatusEnum = createEnum({
  items: [
    { value: '1', label: '正常', tagProps: { type: 'primary' } },
    { value: '0', label: '停用', tagProps: { type: 'primary' } },
  ],
  defaultTag: { type: 'primary' },
})

/** 仓库相关枚举统一导出。
 * 仓库清单不再写死：页面一律读 GET /inventory/warehouse/enabled（dev-20261213-020）。
 */
export const WarehouseEnum = {
  type: WarehouseTypeEnum,
  status: WarehouseStatusEnum,
}
