import { describe, expect, it } from 'vitest'
import { classifyEngineeringFile } from '@/utils/engineeringImageType'

const types = [
  { code: 'STRUCTURE_DRAWING', name: '结构图' },
  { code: 'PANEL_DRAWING', name: '面板图' },
  { code: 'DIE_DRAWING', name: '刀模图' },
  { code: 'DIE_PARAMETER_DRAWING', name: '刀模参数图' },
  { code: 'FILM', name: '菲林' },
  { code: 'PRINT_GUIDE', name: '印刷指导图' },
  { code: 'BOM', name: 'BOM' },
]

describe('classifyEngineeringFile', () => {
  it('按中文类型名识别', () => {
    expect(classifyEngineeringFile('P123_结构图_A.pdf', types)).toBe('STRUCTURE_DRAWING')
    expect(classifyEngineeringFile('面板图-01.png', types)).toBe('PANEL_DRAWING')
  })

  it('按英文别名识别', () => {
    expect(classifyEngineeringFile('P123-PANEL-A2.png', types)).toBe('PANEL_DRAWING')
    expect(classifyEngineeringFile('P123_STRUCTURE.pdf', types)).toBe('STRUCTURE_DRAWING')
  })

  it('刀模参数图并入刀模图，外形尺寸图并入结构图', () => {
    expect(classifyEngineeringFile('DIE_PARAMETER_01.pdf', types)).toBe('DIE_DRAWING')
    expect(classifyEngineeringFile('外形尺寸图-01.pdf', types)).toBe('STRUCTURE_DRAWING')
  })

  it('二字英文短码不裸匹配，TEST 不命中结构图', () => {
    expect(classifyEngineeringFile('TEST-01.pdf', types)).toBe('')
  })

  it('识别不出返回空串，不默认第一项', () => {
    expect(classifyEngineeringFile('scan_0001.pdf', types)).toBe('')
  })
})
