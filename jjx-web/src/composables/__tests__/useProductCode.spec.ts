import { describe, expect, it } from 'vitest'
import { composeProductCode, parseProductCode, normalizeSerial } from '../useProductCode'
const state = { serialNo: '1025', panelType: 'P', panelFeature: 'W', circuitType: 'O', circuitFeature: 'O' }
describe('useProductCode 横线编码与历史兼容', () => {
  it('生成编码和只读机种号', () => {
    expect(composeProductCode('YL', state)).toMatchObject({ productCode: 'YL-1025-PWOO', machineModel: 'YL-1025' })
  })
  it.each(['YL-1025-PWOO', 'YL1025PWOO', 'YL-1025PWOO'])('反解 %s', code => {
    expect(parseProductCode(code)).toMatchObject({ ...state, customerShort: 'YL', machineModel: 'YL-1025' })
  })
  it.each(['YL--1025-PWOO', 'YL1025-PWOO', 'YL-1025-XXXX', 'YL-10255-PWOO', 'PROD20261204001'])('拒绝无法解析的编码 %s', code => {
    expect(parseProductCode(code)).toBeNull()
  })
  it('保留零前缀，跨999不回绕', () => {
    expect(normalizeSerial('9')).toBe('009')
    expect(normalizeSerial('1000')).toBe('1000')
    expect(normalizeSerial('10000')).toBe('')
    expect(composeProductCode('YL', { ...state, serialNo: '9' })?.productCode).toBe('YL-009-PWOO')
  })
  it('拒绝非法简称和结构位', () => {
    expect(composeProductCode('Y-L', state)).toBeNull()
    expect(composeProductCode('YL', { ...state, panelType: 'X' })).toBeNull()
  })
})
