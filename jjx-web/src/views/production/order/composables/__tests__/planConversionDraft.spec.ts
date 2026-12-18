import { beforeEach, describe, expect, it, vi } from 'vitest'
import { savePlanConversionDraft, readPlanConversionDraft, discardPlanConversionDraft } from '../planConversionDraft'
beforeEach(() => { sessionStorage.clear(); vi.useRealTimers() })
describe('转工单会话草稿', () => {
  it('拆分行日期优先级备注和油墨选择完整恢复，彼此独立且不引用原对象', () => {
    const draft = { plan: { orderId: 7, remainingQuantity: 800 }, createInk: false,
      rows: [{ plannedQuantity: 100, planStartDate: '2026-12-19', planEndDate: '2026-12-21', priority: 'high', remark: '先做' },
        { plannedQuantity: 200, planStartDate: '2026-12-22', planEndDate: '2026-12-23', priority: 'medium', remark: '后做' }] }
    const token = savePlanConversionDraft(draft)
    draft.rows[0].plannedQuantity = 999
    expect(readPlanConversionDraft(token)?.rows.map(row => row.plannedQuantity)).toEqual([100, 200])
    expect(readPlanConversionDraft(token)?.rows[0]).toMatchObject({ priority: 'high', remark: '先做', planEndDate: '2026-12-21' })
    expect(readPlanConversionDraft(token)?.createInk).toBe(false)
    discardPlanConversionDraft(token)
    expect(readPlanConversionDraft(token)).toBeNull()
  })
  it('过期与损坏草稿不恢复', () => {
    vi.useFakeTimers()
    const token = savePlanConversionDraft({ plan: { orderId: 1 }, rows: [{}], createInk: true })
    vi.advanceTimersByTime(5 * 60 * 60 * 1000)
    expect(readPlanConversionDraft(token)).toBeNull()
    expect(readPlanConversionDraft('../../bad')).toBeNull()
    vi.useRealTimers()
  })
})
