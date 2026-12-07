import { createNamedEnum } from '@/enums/base'

/**
 * 变更需求原型枚举（dev-20261207-019）。
 *
 * 说明：本模块只做演示，后端尚无对应正式枚举；这里集中放原型口径，
 * 页面只允许引用具名成员，禁止裸字符串判断（status 枚举规则）。
 */

/** 变更模块：固定五个，网版归菲林域不单列 */
export const ChangeModuleEnum = createNamedEnum(
  {
    BOM: { value: 'BOM', label: 'BOM', tagProps: { type: 'primary' } },
    ROUTING: { value: 'ROUTING', label: '工艺路线', tagProps: { type: 'success' } },
    FILM: { value: 'FILM', label: '菲林', tagProps: { type: 'warning' } },
    DRAWING: { value: 'DRAWING', label: '图纸', tagProps: { type: 'info' } },
    SPEC: { value: 'SPEC', label: '作业规范', tagProps: { type: 'danger' } },
  },
  { type: 'info' }
)
export type ChangeModule = 'BOM' | 'ROUTING' | 'FILM' | 'DRAWING' | 'SPEC'

/** 变更动作 */
export const ChangeActionEnum = createNamedEnum(
  {
    ADD: { value: 'ADD', label: '新增', tagProps: { type: 'success' } },
    UPDATE: { value: 'UPDATE', label: '修改', tagProps: { type: 'warning' } },
    REMOVE: { value: 'REMOVE', label: '删除', tagProps: { type: 'danger' } },
  },
  { type: 'info' }
)
export type ChangeAction = 'ADD' | 'UPDATE' | 'REMOVE'

/** 变更需求单状态：首版无会签审核，提交即待执行 */
export const ChangeRequestStatusEnum = createNamedEnum(
  {
    DRAFT: { value: 'DRAFT', label: '草稿', tagProps: { type: 'info' } },
    PENDING: { value: 'PENDING', label: '待执行', tagProps: { type: 'warning' } },
    EXECUTING: { value: 'EXECUTING', label: '执行中', tagProps: { type: 'primary' } },
    EFFECTIVE: { value: 'EFFECTIVE', label: '已生效', tagProps: { type: 'success' } },
    CLOSED: { value: 'CLOSED', label: '已关闭', tagProps: { type: 'info' } },
  },
  { type: 'info' }
)
export type ChangeRequestStatus = 'DRAFT' | 'PENDING' | 'EXECUTING' | 'EFFECTIVE' | 'CLOSED'

/** 影响提示等级 */
export const ImpactLevelEnum = createNamedEnum(
  {
    INFO: { value: 'INFO', label: '提示', tagProps: { type: 'info' } },
    WARN: { value: 'WARN', label: '注意', tagProps: { type: 'warning' } },
  },
  { type: 'info' }
)
export type ImpactLevel = 'INFO' | 'WARN'

/** 模块展示顺序（勾选与录入分区共用） */
export const CHANGE_MODULE_ORDER: ChangeModule[] = ['BOM', 'ROUTING', 'FILM', 'DRAWING', 'SPEC']
