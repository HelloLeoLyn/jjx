// src/enums/inventory/WarehouseEnum.ts
import { createEnum } from '../base'

/**
 * 仓库类型枚举
 */
export const WarehouseTypeEnum = createEnum({
  items: [
    { value: 'normal', label: '普通仓库', tagProps: { type: 'primary' } },
    { value: 'quality', label: '质检仓库', tagProps: { type: 'primary' } },
    { value: 'finished', label: '成品仓库', tagProps: { type: 'primary' } },
    { value: 'scrap', label: '废品仓库', tagProps: { type: 'primary' } },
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
 * 仓库类型标准（半成品仓是否新增 semi）待仓库规划确定，届时只改本枚举与主数据。
 */
export const WarehouseEnum = {
  type: WarehouseTypeEnum,
  status: WarehouseStatusEnum,
}
