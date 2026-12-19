import { describe, expect, it } from 'vitest'
import {
  InboundOrderStatusEnum as Order,
  InspectionResultEnum as Result,
} from '@/enums/inventory/InboundEnum'
import { QualityReviewStatus as Review, InspectionResult } from '@/enums/quality/InspectionEnum'
import {
  iqcEntryProblems,
  iqcWorkbenchProgress,
  iqcRowAwaitingEntry,
} from '../iqcWorkbenchProgress'

const ready = (extra = {}) => ({
  quantity: 10,
  qualifiedQuantity: 10,
  rejectedQuantity: 0,
  acceptedQuantity: 0,
  inspectionResult: Result.PASS.value,
  reviewStatus: Review.DRAFT,
  inspectionItems: [{ checkItem: '外观', result: InspectionResult.PASS }],
  ...extra,
})
const order = Order.PENDING.value

describe('IQC 同一校验驱动流程与提交', () => {
  it('三行未录：录入阶段、提交禁用；只读账号同样看到业务进度', () => {
    const rows = Array.from({ length: 3 }, () =>
      ready({ inspectionResult: '', qualifiedQuantity: 0 })
    )
    expect(iqcWorkbenchProgress(rows, order)).toMatchObject({
      stage: 0,
      incomplete: 3,
      ready: 0,
      canSubmit: false,
    })
  })
  it('已录且实测留空允许待提交，计算不修改原始接收量', () => {
    const row = ready()
    expect(iqcWorkbenchProgress([row], order)).toMatchObject({
      stage: 1,
      ready: 1,
      canSubmit: true,
    })
    expect(row.acceptedQuantity).toBe(0)
  })
  it('数量相符但尚未判定不可跳过；检验项目未判定也不可提交', () => {
    expect(iqcEntryProblems(ready({ inspectionResult: '' }))).toContain('请完成检验判定')
    expect(
      iqcWorkbenchProgress([ready({ inspectionItems: [{ checkItem: '外观' }] })], order).canSubmit
    ).toBe(false)
  })
  it('不合格沿用原因与缺陷校验，不另造规则', () => {
    const row = ready({
      inspectionResult: Result.FAIL.value,
      qualifiedQuantity: 8,
      rejectedQuantity: 2,
      inspectionItems: [],
    })
    expect(iqcEntryProblems(row).join()).toContain('补充说明')
    row.inspectionItems = [
      { checkItem: '外观', result: InspectionResult.FAIL, maQuantity: 2 },
    ] as any
    expect(iqcEntryProblems(row)).toEqual([])
  })
  it('混合状态：优先提示未录，但已提交行仍显示待复核数量', () => {
    const rows = [
      ready({ qualifiedQuantity: 0 }),
      ready({ reviewStatus: Review.PENDING }),
      ready({ reviewStatus: Review.APPROVED }),
    ]
    expect(iqcWorkbenchProgress(rows, order)).toMatchObject({
      stage: 0,
      incomplete: 1,
      pending: 1,
      approved: 1,
    })
    rows[0] = ready()
    expect(iqcWorkbenchProgress(rows, order)).toMatchObject({
      stage: 1,
      canSubmit: true,
      pending: 1,
    })
  })
  it('提交→主管复核→确认入库→完成', () => {
    expect(iqcWorkbenchProgress([ready({ reviewStatus: Review.PENDING })], order).stage).toBe(2)
    expect(
      iqcWorkbenchProgress([ready({ reviewStatus: Review.APPROVED })], Order.APPROVED.value).stage
    ).toBe(3)
    expect(
      iqcWorkbenchProgress([ready({ reviewStatus: Review.APPROVED })], Order.COMPLETED.value).stage
    ).toBe(4)
  })
  it('已完成原单仍有复检草稿时，复检数量校验与录入入口保留', () => {
    const row = ready({ quantity: 100, isReinspection: true, reinspectionQuantity: 10 })
    expect(iqcRowAwaitingEntry(row, Order.COMPLETED.value)).toBe(true)
    expect(iqcWorkbenchProgress([row], Order.COMPLETED.value).stage).toBe(1)
    row.qualifiedQuantity = 100
    expect(iqcWorkbenchProgress([row], Order.COMPLETED.value).canSubmit).toBe(false)
  })
})
