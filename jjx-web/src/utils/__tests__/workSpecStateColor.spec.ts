import { describe, expect, it } from 'vitest'
import { specStateTagType, specVersionTagType } from '@/utils/workSpecStateColor'
import { WorkSpecDraftState, WorkSpecVersionStatus } from '@/enums/product/workSpec'

describe('作业规范页状态配色口径（dev-20261210-010）', () => {
  it('状态只表达状态：已定版绿、依据已变红，其余中性灰', () => {
    expect(specStateTagType(WorkSpecDraftState.FINALIZED.value)).toBe('success')
    expect(specStateTagType(WorkSpecDraftState.BASIS_CHANGED.value)).toBe('danger')
    expect(specStateTagType(WorkSpecDraftState.PREPARING.value)).toBe('info')
    expect(specStateTagType(WorkSpecDraftState.PENDING_REVIEW.value)).toBe('info')
    expect(specStateTagType(WorkSpecDraftState.UNPREPARED.value)).toBe('info')
    expect(specStateTagType(WorkSpecDraftState.UNKNOWN.value)).toBe('info')
  })

  it('版本行待审核不再用警示黄，其余保留版本枚举配色', () => {
    expect(specVersionTagType(WorkSpecVersionStatus.PENDING.value)).toBe('info')
    expect(specVersionTagType(WorkSpecVersionStatus.PUBLISHED.value)).toBe('success')
    expect(specVersionTagType(WorkSpecVersionStatus.DRAFT.value)).toBe('primary')
    expect(specVersionTagType(WorkSpecVersionStatus.REJECTED.value)).toBe('danger')
    expect(specVersionTagType(WorkSpecVersionStatus.RETIRED.value)).toBe('info')
  })
})
