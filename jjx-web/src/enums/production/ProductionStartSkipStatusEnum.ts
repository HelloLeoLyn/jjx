import { createNamedEnum } from '@/enums/base'

/** 开工跳过前置条件审核状态（对应 production_start_skip.status）。 */
export const ProductionStartSkipStatusEnum = createNamedEnum(
  {
    PENDING: { value: 0, label: '待审核', tagProps: { type: 'warning' } },
    APPROVED: { value: 1, label: '已通过', tagProps: { type: 'success' } },
    REJECTED: { value: 2, label: '已驳回', tagProps: { type: 'danger' } },
  },
  { type: 'info' }
)
