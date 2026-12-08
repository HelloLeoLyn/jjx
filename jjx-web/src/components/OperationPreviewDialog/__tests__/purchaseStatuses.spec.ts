import { describe, expect, it } from 'vitest'
import { purchaseOperations } from '../registry'

const byKey = Object.fromEntries(purchaseOperations.map((op) => [op.key, op]))

describe('采购订单审批弹窗状态口径（dev-20261208-143）', () => {
  it('提交审核：草稿(1) → 待审批(2)', () => {
    expect(byKey['purchase.submitReview']).toMatchObject({ fromStatus: [1], toStatus: 2 })
  })

  it('审核通过：待审批(2) → 已批准(3)', () => {
    expect(byKey['purchase.approve']).toMatchObject({ fromStatus: [2], toStatus: 3 })
  })

  it('审核驳回：待审批(2) → 已拒绝(4)', () => {
    expect(byKey['purchase.reject']).toMatchObject({ fromStatus: [2], toStatus: 4 })
  })

  it('取消订单：草稿/已拒绝 → 已取消(5)', () => {
    expect(byKey['purchase.cancel']).toMatchObject({ fromStatus: [1, 4], toStatus: 5 })
  })

  it('审批类操作不展示内部事件预告', () => {
    for (const key of ['purchase.submitReview', 'purchase.approve', 'purchase.reject', 'purchase.cancel']) {
      expect(byKey[key].suppressEventPreview).toBe(true)
    }
  })
})