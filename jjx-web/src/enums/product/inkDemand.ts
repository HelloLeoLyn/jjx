import { createNamedEnum } from '@/enums/base'
export const InkDemandSourceEnum = createNamedEnum(
  {
    PRODUCTION_ORDER: {
      value: 'PRODUCTION_ORDER',
      label: '生产工单',
      tagProps: { type: 'primary' },
    },
    ENGINEERING_SAMPLE: {
      value: 'ENGINEERING_SAMPLE',
      label: '工程打样',
      tagProps: { type: 'warning' },
    },
    MANUAL: { value: 'MANUAL', label: '手工', tagProps: { type: 'info' } },
  },
  { type: 'info' }
)
export const InkDemandNatureEnum = createNamedEnum(
  {
    CONSUME: { value: 'CONSUME', label: '消耗', tagProps: { type: 'primary' } },
    REPLENISH: { value: 'REPLENISH', label: '备货', tagProps: { type: 'success' } },
  },
  { type: 'info' }
)
export const InkDemandStatusEnum = createNamedEnum(
  {
    OPEN: { value: 'OPEN', label: '待处理', tagProps: { type: 'info' } },
    PARTIAL: { value: 'PARTIAL', label: '部分满足', tagProps: { type: 'warning' } },
    FULFILLED: { value: 'FULFILLED', label: '已满足', tagProps: { type: 'success' } },
    COMPLETED: { value: 'COMPLETED', label: '入库完成', tagProps: { type: 'success' } },
    CLOSED: { value: 'CLOSED', label: '已关闭', tagProps: { type: 'info' } },
  },
  { type: 'info' }
)
