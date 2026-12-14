import { describe, expect, it } from 'vitest'
import {
  allowedPhysicalUnits,
  measurementPolicyError,
  normalizePolicy,
} from '../measurementPolicy'

describe('measurementPolicy', () => {
  it('accepts valid combinations', () => {
    expect(measurementPolicyError({ physicalUnit: 'PCS', priceUnit: 'PCS', mode: 'SAME' })).toBe('')
    expect(measurementPolicyError({ physicalUnit: 'PCS', priceUnit: 'KG', mode: 'PIECE_WEIGHT' })).toBe('')
    expect(measurementPolicyError({ physicalUnit: '㎡', priceUnit: 'KG', mode: 'AREA_WEIGHT' })).toBe('')
    expect(measurementPolicyError({ physicalUnit: 'PCS', priceUnit: 'KG', mode: 'MEASURED_WEIGHT' })).toBe('')
  })

  it('rejects mismatched unit and mode', () => {
    expect(measurementPolicyError({ physicalUnit: 'PCS', priceUnit: 'KG', mode: 'SAME' })).toBe(
      '计价单位与换算方式不匹配',
    )
    expect(measurementPolicyError({ physicalUnit: 'KG', priceUnit: 'KG', mode: 'MEASURED_WEIGHT' })).toBe(
      '实物单位与换算方式不匹配',
    )
    expect(measurementPolicyError({ physicalUnit: 'M', priceUnit: '㎡', mode: 'PIECE_AREA' })).toBe(
      '实物单位与换算方式不匹配',
    )
  })

  it('narrows units by mode and normalizes invalid values', () => {
    expect(allowedPhysicalUnits('PIECE_AREA')).toEqual(['PCS', 'SHEET'])
    expect(
      normalizePolicy({ physicalUnit: 'M', priceUnit: 'KG', mode: 'PIECE_AREA' }),
    ).toEqual({ physicalUnit: 'PCS', priceUnit: '㎡', mode: 'PIECE_AREA' })
    expect(
      normalizePolicy({ physicalUnit: 'PCS', priceUnit: 'KG', mode: 'SAME' }),
    ).toEqual({ physicalUnit: 'PCS', priceUnit: 'PCS', mode: 'SAME' })
  })
})
