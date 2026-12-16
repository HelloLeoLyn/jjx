import { describe, expect, it } from 'vitest'
import { batchHistoryChanges, colorSwatchStyle, formatGrams } from '../batchPresentation'
import { InkBatchStatusEnum } from '@/enums/product/inkBatch'

describe('调配记录展示', () => {
  it('余量最多保留三位小数，不将空值伪装成零', () => {
    expect(formatGrams(1234.567)).toBe('1,234.567')
    expect(formatGrams(0)).toBe('0')
    expect(formatGrams(null)).toBe('—')
    expect(formatGrams('bad')).toBe('—')
  })
  it('仅合法色值形成色样，不将色号或说明猜成颜色', () => {
    expect(colorSwatchStyle('#c8102e').backgroundColor).toBe('#c8102e')
    expect(colorSwatchStyle('RAL 1000').backgroundColor).toBe('transparent')
    expect(colorSwatchStyle('客户样卡').border).toContain('dashed')
  })
  it('履历只列变化字段，保留零值与删除信息，状态复用枚举', () => {
    const changes = batchHistoryChanges(
      {
        remainingGrams: 140,
        colorNo: 'C1',
        solvent: '酒精',
        status: InkBatchStatusEnum.AVAILABLE.value,
      },
      { remainingGrams: 0, colorNo: 'C1', status: InkBatchStatusEnum.VOID.value }
    )
    expect(changes).toEqual([
      { field: '剩余量', before: '140 g', after: '0 g' },
      { field: '溶剂说明', before: '酒精', after: '未设置' },
      { field: '状态', before: '可用', after: '报废' },
    ])
  })
  it('原料增减与重量变化可读，不输出原始快照，且不修改数据', () => {
    const before = { materials: [{ materialId: 1, name: '黄墨', weight: 100, percentage: 100 }] }
    const after = {
      materials: [
        { materialId: 1, name: '黄墨', weight: 80, percentage: 80 },
        { materialId: 2, name: '白墨', weight: 20 },
      ],
    }
    const changes = batchHistoryChanges(before, after)
    expect(changes[0]?.field).toBe('原料配方')
    expect(changes[0]?.before).toContain('重量：100 g')
    expect(changes[0]?.after).toContain('白墨')
    expect(changes[0]?.after).toContain('配比：80%')
    expect(changes[0]?.after).not.toContain('{')
    expect(before.materials[0]?.weight).toBe(100)
  })
  it('创建、旧版缺失快照与未知字段均可展示', () => {
    expect(batchHistoryChanges()).toEqual([])
    expect(batchHistoryChanges(undefined, { solvent: '', purpose: null })).toEqual([])
    expect(batchHistoryChanges(undefined, { worker: '张三', futureField: '旧值' })).toEqual([
      { field: '调墨员', before: '未设置', after: '张三' },
      { field: '其他信息（futureField）', before: '未设置', after: '旧值' },
    ])
  })
})
