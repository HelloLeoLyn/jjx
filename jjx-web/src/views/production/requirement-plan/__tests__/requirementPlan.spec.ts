import { describe, expect, it } from 'vitest'
import { formatQty, hasGap, readOnlyNotice, summarizePlan, planRows } from '../planModel'
import type { RequirementLine } from '@/types/production/requirementPlan'

const line = (patch: Partial<RequirementLine>): RequirementLine => ({
  materialId: 1,
  materialCode: 'M1',
  materialName: '材料1',
  ...patch,
})

describe('需求计划展示口径（dev-20261111-007）', () => {
  it('只统计缺口行，0/负值不算缺料', () => {
    const totals = summarizePlan([
      line({ stockUnit: 'PCS', gapQtyApprox: 100, makeGapQtyApprox: 40, purchaseGapQtyApprox: 60 }),
      line({ materialId: 2, gapQtyApprox: 0 }),
      line({ materialId: 3, gapQtyApprox: -5 }),
    ])
    expect(totals.lineCount).toBe(3)
    expect(totals.gapLineCount).toBe(1)
    expect(totals.byUnit[0]).toEqual({ unit: 'PCS', productionQty: 40, purchaseQty: 60 })
  })

  it('空值与 NaN 按 0 处理，不让 NaN 污染合计', () => {
    const totals = summarizePlan([line({ gapQtyApprox: null, productionSupply: Number.NaN })])
    expect(totals.byUnit[0].productionQty).toBe(0)
    expect(totals.byUnit[0].purchaseQty).toBe(0)
    expect(hasGap(line({ gapQtyApprox: null }))).toBe(false)
  })

  it('展示格式去掉尾随 0，空值显示破折号', () => {
    expect(formatQty(100)).toBe('100')
    expect(formatQty(2.5)).toBe('2.5')
    expect(formatQty(0.33333)).toBe('0.3333')
    expect(formatQty(null)).toBe('—')
  })

  it('服务端未支持 confirm 时提示只读，不能暗示已占用', () => {
    const notice = readOnlyNotice({ confirmSupported: false, note: '' } as any)
    expect(notice).toContain('不占用库存')
    expect(readOnlyNotice(null)).toContain('只读')
  })
})

describe('逐层需求表', () => {
  it('异单位分列，不产生混合总缺口', () => {
    const result = summarizePlan([
      line({ stockUnit: 'PCS', purchaseGapQtyApprox: 10 }),
      line({ materialId: 2, stockUnit: 'G', purchaseGapQtyApprox: 80 }),
    ])
    expect(result.byUnit).toEqual([
      { unit: 'PCS', productionQty: 0, purchaseQty: 10 },
      { unit: 'G', productionQty: 0, purchaseQty: 80 },
    ])
    expect(result).not.toHaveProperty('gapQty')
  })
  it('成品需求100与新增生产80分列，并直接使用后端物料需求160', () => {
    const rows = planRows({
      productId: 1,
      productUnit: 'PCS',
      productRequirement: {
        demandQuantity: 100,
        stockOnHand: 20,
        stockReserved: 0,
        safeStock: 0,
        safeStockDeducted: false,
        availableForDemand: 20,
        allocatedStock: 20,
        productionQtyExact: '80/1',
        productionQtyApprox: 80,
      },
      lines: [
        line({
          make: true,
          stockUnit: 'PCS',
          lossAppliedQtyApprox: 160,
          makeGapQtyApprox: 90,
          purchaseGapQtyApprox: 0,
        }),
      ],
    })
    expect(rows[0]).toMatchObject({
      rowKey: 'product:1',
      kind: '成品',
      demand: 100,
      productionQty: 80,
    })
    expect(rows[1]).toMatchObject({
      rowKey: 'material:1',
      kind: '半成品',
      demand: 160,
      productionQty: 90,
    })
  })
})
