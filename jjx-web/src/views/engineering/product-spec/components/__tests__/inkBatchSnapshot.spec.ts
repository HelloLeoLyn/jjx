import { describe, it, expect, vi } from 'vitest'
import { mount } from '@vue/test-utils'
import InkMixingPaper from '../InkMixingPaper.vue'
import { inkRecordPages, inkRecordRowCount, makePages, type DocsetData } from '../docset'
import { normalizeWorkSpec, workSpecContent } from '@/api/product/workSpec'
import type { InkBatch } from '@/api/engineering/inkBatch'
vi.mock('@/utils/request', () => ({ default: {} }))

const record = (count = 1): InkBatch => ({ batchId: 1, revision: 1, tankNo: '历史罐', colorNo: '历史色号', colorSample: '#000000', machineType: '历史机种', solvent: '历史溶剂', worker: '历史调墨员', mixedDate: '2026-12-02', remainingGrams: 1, status: 'AVAILABLE', totalGrams: count, materials: Array.from({ length: count }, (_, i) => ({ name: `原料${i + 1}`, weight: 1, percentage: 1 })) })
describe('规范油墨调配快照', () => {
  it('动态分页按流水顺序保留全部记录和原料', () => {
    const records = Array.from({ length: 7 }, (_, index) => ({ ...record(), batchId: index + 1 }))
    const pages = inkRecordPages(records)
    expect(pages[0]).toHaveLength(5)
    expect(pages[1]).toHaveLength(2)
    expect(pages.flat().map(item => item.batchId)).toEqual(records.map(item => item.batchId))
    const longRecipe = record(52)
    expect(inkRecordPages([longRecipe]).flatMap(page => page).flatMap(item => item.materials)).toHaveLength(52)
    expect(inkRecordRowCount({ ...record(), colorSampleNote: '色样说明'.repeat(30) })).toBeGreaterThan(5)
  })
  it('规范归一化与提交保留记录，显示只读快照且不请求当前主数据', () => {
    const source = record()
    const normalized = normalizeWorkSpec({ inkBatches: [source], inkWarnings: ['当前油墨不足'] })
    source.materials[0].name = '后来修改'
    const content = workSpecContent(normalized)
    expect(content.inkBatches![0].materials[0].name).toBe('原料1')
    expect(content).not.toHaveProperty('inkWarnings')
    const page = mount(InkMixingPaper, { props: { records: normalized.inkBatches } })
    expect(page.text()).toContain('历史罐'); expect(page.text()).toContain('历史调墨员'); expect(page.text()).not.toContain('后来修改')
  })
  it('大配方与多罐分页不丢原料，旧规范仍保留空白表', () => {
    const data = { product: {}, bom: {}, routing: { items: [] }, files: [], warnings: [], workSpec: normalizeWorkSpec({ inkBatches: [record(37)] }) } as DocsetData
    const pages = makePages(data, ['ink'], [], {})
    expect(pages).toHaveLength(2)
    expect(pages.flatMap(page => page.inkRecords || []).flatMap(item => item.materials).map(item => item.name)).toEqual(record(37).materials.map(item => item.name))
    expect(pages.every(page => (page.inkRecords?.length || 0) <= 5)).toBe(true)
    const legacy = mount(InkMixingPaper, { props: { productCode: 'P1' } })
    expect(legacy.findAll('.ink-grid')).toHaveLength(5)
  })
})
