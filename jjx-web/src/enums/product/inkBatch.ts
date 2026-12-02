import { createNamedEnum } from '@/enums/base'

export const InkBatchStatusEnum = createNamedEnum({
  AVAILABLE: { value: 'AVAILABLE', label: '可用', tagProps: { type: 'success' } },
  EXHAUSTED: { value: 'EXHAUSTED', label: '用完', tagProps: { type: 'info' } },
  VOID: { value: 'VOID', label: '作废', tagProps: { type: 'danger' } },
}, { type: 'info' })

export const InkKitResourceTypeEnum = createNamedEnum({
  INK: { value: 'INK', label: '油墨', tagProps: { type: 'warning' } },
}, {})
