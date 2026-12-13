// src/enums/sales/DrawingTaskEnum.ts
import { createNamedEnum } from '../base'

/**
 * 工程出图任务状态（对应后端 OrderDrawingTask.Status，dev-20261212-016）。
 * 状态流转与可执行动作以后端为准；前端只用名称、颜色和页面动作开关。
 */
export const DrawingTaskStatusEnum = createNamedEnum(
  {
    PENDING: { value: 'PENDING', label: '待出图', tagProps: { type: 'warning' } },
    DONE: { value: 'DONE', label: '已出图', tagProps: { type: 'success' } },
    WITHDRAWN: { value: 'WITHDRAWN', label: '已撤回', tagProps: { type: 'info' } },
    INVALID: { value: 'INVALID', label: '已失效', tagProps: { type: 'danger' } },
  },
  { type: 'info' }
)
