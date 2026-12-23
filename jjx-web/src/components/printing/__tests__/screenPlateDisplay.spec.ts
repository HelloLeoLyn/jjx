import { describe, expect, it } from 'vitest'
import {
  plateProductText,
  plateStyleVersionLabel,
  plateStyleVersionNo,
  plateTime,
  plateUsageAnomalyText,
  plateUsageDetailLines,
  plateUsageSummary,
} from '../screenPlateDisplay'

describe('网版列表版本/来源展示', () => {
  it('优先逐行版本；单版本来源才回退头部；混合版本不共用头部版本', () => {
    expect(plateStyleVersionNo({ filmVersionNo: 6, styles: [{ styleId: 1 }, { styleId: 2 }] }, { styleNo: 'S1' })).toBe(6)
    expect(plateStyleVersionLabel({ filmVersionNo: 6, styles: [{ styleId: 1 }, { styleId: 2 }] }, { styleNo: 'S1' })).toBe('V6')
    expect(plateStyleVersionNo({ filmVersionNo: 6, styles: [{ styleId: 1, versionNo: 2 }, { styleId: 2, versionNo: 3 }] }, { styleId: 2, versionNo: 3 })).toBe(3)
    expect(plateStyleVersionLabel({ filmVersionNo: 6, styles: [{ styleId: 1, versionNo: 2 }, { styleId: 2 }] }, { styleId: 2 })).toBe('版本未记录')
    expect(plateStyleVersionLabel({ filmVersionNo: 6, styles: [{ styleId: 1, versionNo: 2 }] }, { styleId: 1, versionNo: 2 })).toBe('V2')
    expect(plateStyleVersionLabel({ styles: [{ styleId: 1 }] }, { styleId: 1 })).toBe('版本未记录')
  })

  it('时间统一到分钟，缺失或异常不伪造', () => {
    expect(plateTime('2026-12-23 09:30:45')).toBe('2026-12-23 09:30')
    expect(plateTime('2026-12-23T09:30:45.000+08:00')).toBe('2026-12-23 09:30')
    expect(plateTime('')).toBe('—')
    expect(plateTime(null)).toBe('—')
  })

  it('产品编码名称相同时只显示一次', () => {
    expect(plateProductText({ productCode: 'P-001', productName: 'P-001' })).toBe('P-001')
    expect(plateProductText({ productCode: 'P-001', productName: '抽屉盒' })).toBe('P-001 抽屉盒')
    expect(plateProductText({ productCode: null, productName: '抽屉盒' })).toBe('抽屉盒')
  })
})

describe('网版真实占用展示', () => {
  const usage = {
    state: 'IN_USE' as const,
    production: [{ orderNo: 'WO-301', processName: '印刷', startTime: '2026-12-23 09:30:45' }],
    samples: [{ orderNo: 'SO-501', roundNo: 2, processName: '打样印刷' }],
    anomalies: [],
  }

  it('列表与详情都显示真实工单/打样单及工序', () => {
    expect(plateUsageSummary(usage)).toBe('使用中：生产：WO-301 · 印刷；打样：SO-501 · 打样印刷')
    expect(plateUsageDetailLines(usage)).toEqual([
      '生产占用：WO-301 · 印刷（开始 2026-12-23 09:30）',
      '打样占用：SO-501 · 第2轮 · 打样印刷',
    ])
  })

  it('缺失或读取失败不伪装空闲，异常独立展示', () => {
    expect(plateUsageSummary(null)).toBe('占用未记录')
    expect(plateUsageAnomalyText(null)).toBe('占用资料未记录')
    expect(plateUsageSummary({ state: 'UNKNOWN', production: [], samples: [], anomalies: ['生产占用读取失败'] })).toBe('占用未知')
    expect(plateUsageAnomalyText({ state: 'UNKNOWN', production: [], samples: [], anomalies: ['生产占用读取失败'] })).toBe('生产占用读取失败')
    expect(plateUsageAnomalyText({ state: 'IDLE', production: [], samples: [], anomalies: [] })).toBe('—')
  })
})
