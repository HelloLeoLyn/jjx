// src/enums/engineering/WorkItemEnum.ts
import { createNamedEnum } from '../base'

/** 工程任务类型/状态（对应后端 EngineeringWorkItem.Type/Status，dev-20261213-002）。 */
export const WorkItemTypeEnum = createNamedEnum(
  {
    SPEC_PREP: { value: 'SPEC_PREP', label: '规范准备', tagProps: { type: 'warning' } },
    DRAWING: { value: 'DRAWING', label: '工程出图', tagProps: { type: 'primary' } },
  },
  { type: 'info' }
)

export const WorkItemStatusEnum = createNamedEnum(
  {
    PENDING: { value: 'PENDING', label: '待处理', tagProps: { type: 'warning' } },
    DONE: { value: 'DONE', label: '已完成', tagProps: { type: 'success' } },
    INVALID: { value: 'INVALID', label: '已失效', tagProps: { type: 'danger' } },
  },
  { type: 'info' }
)

export const WorkItemDemandStatusEnum = createNamedEnum(
  {
    PENDING: { value: 'PENDING', label: '待复评', tagProps: { type: 'warning' } },
    CLOSED: { value: 'CLOSED', label: '已关闭', tagProps: { type: 'info' } },
  },
  { type: 'info' }
)
