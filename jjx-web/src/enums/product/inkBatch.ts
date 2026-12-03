import { createNamedEnum } from '@/enums/base'

export const InkBatchStatusEnum = createNamedEnum({
  AVAILABLE: { value: 'AVAILABLE', label: '可用', tagProps: { type: 'success' } },
  EXHAUSTED: { value: 'EXHAUSTED', label: '用完', tagProps: { type: 'info' } },
  VOID: { value: 'VOID', label: '作废', tagProps: { type: 'danger' } },
}, { type: 'info' })

export const InkSourceTypeEnum = createNamedEnum({
  PRODUCTION_ORDER: { value: 'PRODUCTION_ORDER', label: '生产工单', tagProps: { type: 'primary' } },
  WORK_SPEC: { value: 'WORK_SPEC', label: '作业规范', tagProps: { type: 'success' } },
  MANUAL: { value: 'MANUAL', label: '手工/备货', tagProps: { type: 'info' } },
}, { type: 'info' })

export const InkKitResourceTypeEnum = createNamedEnum({
  INK: { value: 'INK', label: '油墨', tagProps: { type: 'warning' } },
}, {})
