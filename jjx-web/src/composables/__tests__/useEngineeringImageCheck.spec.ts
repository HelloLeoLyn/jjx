import { describe, expect, it } from 'vitest'
import { atlasSignal } from '@/composables/useEngineeringImageCheck'

describe('工程图片页签圆点（dev-20261210-011）', () => {
  it('未就绪不画圆点，避免先绿后红', () => {
    expect(
      atlasSignal({ ready: false, missingRequired: [], missingOptional: [], total: 0 })
    ).toBeNull()
  })

  it('缺必需图时用与服务端一致的缺项名', () => {
    expect(
      atlasSignal({ ready: true, missingRequired: ['正视图'], missingOptional: ['爆炸图'], total: 8 })
    ).toEqual({ status: 'missing', tip: '缺项：正视图' })
  })

  it('只剩建议项时仍算齐全，只在提示里带出', () => {
    expect(
      atlasSignal({ ready: true, missingRequired: [], missingOptional: ['爆炸图'], total: 8 })
    ).toEqual({ status: 'ok', tip: '工程图片齐全；建议补充：爆炸图' })
  })

  it('全部齐全时不给黄色信号', () => {
    expect(
      atlasSignal({ ready: true, missingRequired: [], missingOptional: [], total: 6 })
    ).toEqual({ status: 'ok', tip: '工程图片齐全（6 份）' })
  })
})
