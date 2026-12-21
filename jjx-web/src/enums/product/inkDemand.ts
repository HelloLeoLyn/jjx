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
/** 需求行有效覆盖状态（与需求状态独立）：PLANNED/RESERVED/POSTED 为单一来源部分覆盖，PARTIAL 为多来源部分覆盖，COVERED 为有效覆盖满足需求。 */
export const InkCoverageStatusEnum = createNamedEnum(
  {
    NONE: { value: 'NONE', label: '未处理', tagProps: { type: 'info' } },
    PLANNED: { value: 'PLANNED', label: '调配计划中', tagProps: { type: 'warning' } },
    RESERVED: { value: 'RESERVED', label: '库存已分配', tagProps: { type: 'primary' } },
    POSTED: { value: 'POSTED', label: '已实际领用', tagProps: { type: 'success' } },
    PARTIAL: { value: 'PARTIAL', label: '部分覆盖', tagProps: { type: 'warning' } },
    COVERED: { value: 'COVERED', label: '有效覆盖', tagProps: { type: 'success' } },
  },
  { type: 'info' }
)
/** 009：需求行分配状态——PLANNED=合并调墨计划，POSTED=领用回填已挂流水。 */
export const InkAllocationStatusEnum = createNamedEnum(
  {
    PLANNED: { value: 'PLANNED', label: '计划中', tagProps: { type: 'warning' } },
    POSTED: { value: 'POSTED', label: '已过账', tagProps: { type: 'success' } },
    RELEASED: { value: 'RELEASED', label: '已释放', tagProps: { type: 'info' } },
  },
  { type: 'info' }
)
