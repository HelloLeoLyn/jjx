import { describe, it, expect, vi } from 'vitest'
import { mount } from '@vue/test-utils'
import InkMixingPaper from '../InkMixingPaper.vue'
import { makePages, type DocsetData } from '../docset'
import { normalizeWorkSpec, workSpecContent } from '@/api/product/workSpec'
import type { InkBatch } from '@/api/engineering/inkBatch'
vi.mock('@/utils/request', () => ({ default: {} }))

const record = (count = 1): InkBatch => ({ batchId: 1, revision: 1, tankNo: '历史罐', colorNo: '历史色号', colorSample: '#000000', machineType: '历史机种', solvent: '历史溶剂', worker: '历史调墨员', mixedDate: '2026-12-02', remainingGrams: 1, status: 'AVAILABLE', totalGrams: count, materials: Array.from({ length: count }, (_, i) => ({ name: `原料${i + 1}`, weight: 1, percentage: 1 })) })
describe('规范油墨调配快照', () => {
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
  it('旧规范仍可读取，但无工单打印使用色号需求而非历史罐', () => {
    const data = { product: {}, bom: {}, routing: { items: [{ majorCategory: 'PRINT', processName: '面板印刷', printingSnapshot: { requirements: { styles: [{ inkColor: 'C1' }] } } }] }, files: [], warnings: [], workSpec: normalizeWorkSpec({ inkBatches: [record(37)] }) } as DocsetData
    const pages = makePages(data, ['ink'], [], {})
    expect(pages).toHaveLength(1)
    expect(pages[0].inkRecords).toBeUndefined()
    const paper = mount(InkMixingPaper, { props: { productCode: 'P1', inkData: pages[0].inkData } })
    expect(paper.text()).toContain('色号需求表')
    expect(paper.text()).toContain('面板印刷')
    expect(paper.text()).toContain('C1')
    expect(paper.text()).not.toContain('历史罐')
    expect(data.workSpec.inkBatches![0].tankNo).toBe('历史罐')
  })
})
