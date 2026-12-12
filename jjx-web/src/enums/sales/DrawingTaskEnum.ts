// src/enums/sales/DrawingTaskEnum.ts
import { createEnum } from '../base'

/**
 * 工程出图任务状态（对应后端 OrderDrawingTask.Status，dev-20261212-016）。
 * 状态流转与可执行动作以后端为准；前端只用名称、颜色和页面动作开关。
 */
export const DrawingTaskStatusEnum = createEnum<string>({
  items: [
    { value: 'PENDING', label: '待出图', tagProps: { type: 'warning' } },
    { value: 'DONE', label: '已出图', tagProps: { type: 'success' } },
    { value: 'WITHDRAWN', label: '已撤回', tagProps: { type: 'info' } },
    { value: 'INVALID', label: '已失效', tagProps: { type: 'danger' } },
  ],
  defaultTag: { type: 'info' },
})
