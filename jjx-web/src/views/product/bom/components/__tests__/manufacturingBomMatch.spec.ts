import { describe, expect, it } from 'vitest'
import { itemsFingerprint, pickBestScheme, schemeMatchReason } from '../manufacturingBomMatch'
import type { EngineeringBomItem, ManufacturingScheme } from '@/types/product/bom'

const scheme = (patch: Partial<ManufacturingScheme>): ManufacturingScheme =>
  ({
    bomId: 1,
    bomCode: 'M-001',
    bomName: '方案',
    bomVersion: 'V1.0',
    outputType: 'MATERIAL',
    outputId: 9,
    approveStatus: 3,
    ...patch,
  }) as ManufacturingScheme

const item = (patch: Partial<EngineeringBomItem>): EngineeringBomItem =>
  ({
    materialId: 100,
    quantity: 1,
    unit: 'M',
    pitchMm: 80,
    pcsPerPitch: 1,
    lossRate: 0,
    ...patch,
  }) as EngineeringBomItem

describe('生产BOM自动匹配（dev-20261208-157）', () => {
  it('命中顺序：主方案 → 当前版本 → 已批准 → 最近生效', () => {
    const primary = scheme({ bomId: 11, isPrimary: true, isCurrent: false, approveStatus: 1 })
    const current = scheme({ bomId: 12, isCurrent: true, approveStatus: 3 })
    const approved = scheme({ bomId: 13, approveStatus: 3 })
    const history = scheme({ bomId: 14, approveStatus: 1, effectiveDate: '2026-12-01' })
    expect(pickBestScheme([history, approved, current, primary])?.bomId).toBe(11)
    expect(pickBestScheme([history, approved, current])?.bomId).toBe(12)
    expect(pickBestScheme([history, approved])?.bomId).toBe(13)
    expect(pickBestScheme([history])?.bomId).toBe(14)
  })

  it('同优先级按生效日期倒序，空候选返回 null', () => {
    const older = scheme({ bomId: 21, approveStatus: 1, effectiveDate: '2026-11-01' })
    const newer = scheme({ bomId: 22, approveStatus: 1, effectiveDate: '2026-12-01' })
    expect(pickBestScheme([older, newer])?.bomId).toBe(22)
    expect(pickBestScheme([])).toBeNull()
    expect(pickBestScheme(null)).toBeNull()
  })

  it('匹配原因文案', () => {
    expect(schemeMatchReason(scheme({ isPrimary: true }))).toBe('主方案')
    expect(schemeMatchReason(scheme({ isCurrent: true }))).toBe('当前版本')
    expect(schemeMatchReason(scheme({ approveStatus: 3 }))).toBe('已批准')
    expect(schemeMatchReason(scheme({ approveStatus: 1 }))).toBe('历史版本')
  })

  it('内容指纹只比影响用量的字段，忽略行序与展示字段', () => {
    const rows = [item({ materialId: 101, quantity: 0.08 }), item({ materialId: 102, quantity: 1 })]
    const reordered = [item({ materialId: 102, quantity: 1 }), item({ materialId: 101, quantity: 0.08 })]
    expect(itemsFingerprint(rows)).toBe(itemsFingerprint(reordered))
    expect(itemsFingerprint(rows)).toBe(
      itemsFingerprint([{ ...rows[0], remark: '改了备注' } as EngineeringBomItem, rows[1]])
    )
  })

  it('用量或跳距不同则指纹不同', () => {
    const base = [item({ materialId: 101, quantity: 0.08, pitchMm: 80 })]
    expect(itemsFingerprint(base)).not.toBe(itemsFingerprint([item({ materialId: 101, quantity: 0.09, pitchMm: 80 })]))
    expect(itemsFingerprint(base)).not.toBe(itemsFingerprint([item({ materialId: 101, quantity: 0.08, pitchMm: 85 })]))
    expect(itemsFingerprint(base)).not.toBe(itemsFingerprint([item({ materialId: 101, quantity: 0.08, pitchMm: 80, pcsPerPitch: 2 })]))
  })
})
