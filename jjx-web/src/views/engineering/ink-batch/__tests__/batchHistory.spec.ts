import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import BatchHistory from '../components/BatchHistory.vue'

describe('调配履历', () => {
  it('最近变更优先显示，操作人与原因和字段差异一并呈现', () => {
    const entries = [
      {
        by: '张三',
        at: '2026-12-15T10:00:00',
        reason: '更正日期',
        before: { mixedDate: '2026-12-14' },
        after: { mixedDate: '2026-12-15' },
      },
      {
        by: '李四',
        at: '2026-12-16T10:00:00',
        reason: '配方修正',
        before: { materials: [{ name: '白墨', weight: 10 }] },
        after: { materials: [{ name: '白墨', weight: 20 }] },
      },
    ]
    const w = mount(BatchHistory, {
      props: { entries },
      global: {
        stubs: {
          ElCollapse: { template: '<div><slot/></div>' },
          ElCollapseItem: { template: '<div><slot/></div>' },
        },
      },
    })
    const rows = w.findAll('.history-entry')
    expect(rows[0]?.text()).toContain('李四')
    expect(rows[0]?.text()).toContain('配方修正')
    expect(rows[0]?.text()).toContain('重量：20 g')
    expect(rows[0]?.text()).toContain('2026-12-16 10:00:00')
    expect(entries[0]?.by).toBe('张三')
    w.unmount()
  })
  it('没有快照的旧记录保留原因并明确缺失信息', () => {
    const w = mount(BatchHistory, {
      props: { entries: [{ by: '张三', at: '', reason: '历史修正' }] },
      global: {
        stubs: {
          ElCollapse: { template: '<div><slot/></div>' },
          ElCollapseItem: { template: '<div><slot/></div>' },
        },
      },
    })
    expect(w.text()).toContain('历史修正')
    expect(w.text()).toContain('此历史记录未保存变更快照')
    expect(w.findAll('button')).toHaveLength(0)
    w.unmount()
  })
})
