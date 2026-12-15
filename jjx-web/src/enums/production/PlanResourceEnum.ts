import { createNamedEnum } from '../base'

/** 生产计划资源校验状态（dev-20261215-004），与后端 PlanKitStatusEnum 同码。 */
export const PlanKitStatusEnum = createNamedEnum(
  {
    UNCHECKED: { value: 'UNCHECKED', label: '未检查', tagProps: { type: 'info' } },
    READY: { value: 'READY', label: '已齐套', tagProps: { type: 'success' } },
    SHORTAGE: { value: 'SHORTAGE', label: '缺料', tagProps: { type: 'warning' } },
    FAILED: { value: 'FAILED', label: '检查失败', tagProps: { type: 'danger' } },
  },
  { type: 'info' }
)

/** 生产计划资源占用状态（dev-20261215-004），与后端 PlanReserveStatusEnum 同码。 */
export const PlanReserveStatusEnum = createNamedEnum(
  {
    UNOCCUPIED: { value: 'UNOCCUPIED', label: '未占用', tagProps: { type: 'info' } },
    PARTIAL: { value: 'PARTIAL', label: '部分占用', tagProps: { type: 'warning' } },
    OCCUPIED: { value: 'OCCUPIED', label: '已占用', tagProps: { type: 'success' } },
    FAILED: { value: 'FAILED', label: '占用失败', tagProps: { type: 'danger' } },
  },
  { type: 'info' }
)
