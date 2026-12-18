import { beforeEach, describe, expect, it, vi } from 'vitest'

const http = vi.hoisted(() => ({ get: vi.fn(), post: vi.fn(), put: vi.fn(), delete: vi.fn() }))
vi.mock('@/utils/request', () => ({ default: http }))
import { previewMaterialPlan, saveMaterialPlan } from '../materialPlan'

beforeEach(() => {
  Object.values(http).forEach((fn) => fn.mockReset())
})

describe('工单用料方案 API 契约', () => {
  it('按销售订单来源请求统一预览接口并传递来源与产品行', () => {
    const payload = { sourceType: 'salesOrder', sourceId: 3, itemId: 3 }
    previewMaterialPlan(payload)
    expect(http.post).toHaveBeenCalledWith('/production/material-plan/preview', payload)
  })

  it('保存方案把预占勾选、调整量与预览凭证原样交给后端', () => {
    const payload = {
      sourceType: 'workOrder',
      sourceId: 6,
      finishedConsume: 0,
      semiConsume: { '2017': 100 },
      materials: [{ materialId: 2012, quantity: 25 }],
      reserve: true,
      previewToken: 'a'.repeat(64),
    }
    saveMaterialPlan(payload)
    expect(http.post).toHaveBeenCalledWith('/production/material-plan/save', payload)
  })
})
