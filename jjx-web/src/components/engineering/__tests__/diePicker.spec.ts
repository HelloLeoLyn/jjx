import { describe, expect, it } from 'vitest'
import { normalizeDieOption } from '../diePicker'

describe('刀模选择字段归一（dev-20261210-009）', () => {
  it('台账的下划线字段也能取到编号/名称/位置/状态', () => {
    expect(
      normalizeDieOption({
        die_id: 3,
        die_no: 'DM-001',
        die_name: '面板刀',
        location: 'A架一层',
        status: 'AVAILABLE',
      })
    ).toEqual({
      dieId: 3,
      dieNo: 'DM-001',
      dieName: '面板刀',
      location: 'A架一层',
      status: 'AVAILABLE',
    })
  })

  it('缺编号或 ID 的行不参与选择，避免把空编号写进规范', () => {
    expect(normalizeDieOption({ die_id: 3 })).toBeNull()
    expect(normalizeDieOption({ die_no: 'DM-001' })).toBeNull()
    expect(normalizeDieOption(null)).toBeNull()
  })

  it('驼峰字段保持兼容', () => {
    expect(normalizeDieOption({ dieId: 4, dieNo: 'DM-002', dieName: '背胶刀' })?.dieNo).toBe('DM-002')
  })
})
