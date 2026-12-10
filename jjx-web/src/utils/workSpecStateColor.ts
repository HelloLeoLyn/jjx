import { WorkSpecDraftState, WorkSpecVersionStatus } from '@/enums/product/workSpec'

/**
 * 作业规范页的标签配色口径（任务码 dev-20261210-010）。
 * 标签色只表达「规范处于哪个状态」：已定版绿、依据已变红保持不变，其余状态一律中性灰；
 * 黄/红只用于数据问题（有未保存改动、依据已变、缺项由问题面板承担）。
 * 列表页与筛选页仍用枚举自带的 tagProps，不受这里影响。
 */
export type SpecStateTagType = 'success' | 'danger' | 'info'

export function specStateTagType(state: string): SpecStateTagType {
  if (state === WorkSpecDraftState.FINALIZED.value) return 'success'
  if (state === WorkSpecDraftState.BASIS_CHANGED.value) return 'danger'
  return 'info'
}

/** 版本行：待审核不再使用警示黄；其余版本状态保留枚举原配色。 */
export function specVersionTagType(status: string) {
  if (status === WorkSpecVersionStatus.PENDING.value) return 'info'
  return WorkSpecVersionStatus.getTagProps(status).type || 'info'
}
