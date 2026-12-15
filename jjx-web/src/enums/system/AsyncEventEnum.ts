import { createNamedEnum } from '../base'

/** 审核后处理异步事件状态（对应后端 AsyncEventStatusEnum，dev-20261215-003）。 */
export const AsyncEventStatusEnum = createNamedEnum(
  {
    PENDING: { value: 0, label: '待处理', tagProps: { type: 'info' } },
    PROCESSING: { value: 1, label: '处理中', tagProps: { type: 'warning' } },
    SUCCESS: { value: 2, label: '已完成', tagProps: { type: 'success' } },
    FAILED: { value: 3, label: '失败', tagProps: { type: 'danger' } },
  },
  { type: 'info' },
)
