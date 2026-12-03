import { createNamedEnum } from '../base'

export const RequirementStatusEnum = createNamedEnum(
  {
    CONFIRMED: { value: 'CONFIRMED', label: '已确认', tagProps: { type: 'info' } },
    CANCELLED: { value: 'CANCELLED', label: '已取消', tagProps: { type: 'info' } },
    INVALIDATED: { value: 'INVALIDATED', label: '已失效', tagProps: { type: 'info' } },
  },
  { type: 'info' }
)
export const RequirementAllocationStatusEnum = createNamedEnum(
  {
    ACTIVE: { value: 'ACTIVE', label: '占用中', tagProps: { type: 'info' } },
    CONSUMED: { value: 'CONSUMED', label: '已消费', tagProps: { type: 'info' } },
    RELEASED: { value: 'RELEASED', label: '已释放', tagProps: { type: 'info' } },
    TRANSFERRED: { value: 'TRANSFERRED', label: '已转批次预留', tagProps: { type: 'info' } },
  },
  { type: 'info' }
)
export const RequirementDocumentTypeEnum = createNamedEnum(
  {
    PRODUCTION: { value: 'PRODUCTION', label: '生产工单', tagProps: { type: 'info' } },
    PURCHASE: { value: 'PURCHASE', label: '采购订单', tagProps: { type: 'info' } },
  },
  { type: 'info' }
)
export const RequirementSupplyTypeEnum = createNamedEnum(
  {
    STOCK: { value: 'STOCK', label: '现货', tagProps: { type: 'info' } },
    PRODUCTION: { value: 'PRODUCTION', label: '在制', tagProps: { type: 'info' } },
    PURCHASE: { value: 'PURCHASE', label: '在途', tagProps: { type: 'info' } },
  },
  { type: 'info' }
)
