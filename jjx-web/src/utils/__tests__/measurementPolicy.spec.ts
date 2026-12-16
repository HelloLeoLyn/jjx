import { describe, expect, it } from 'vitest'
import {
  allowedPhysicalUnits,
  measurementPolicyError,
  normalizePolicy,
  areaMeasurementPolicy,
} from '../measurementPolicy'

describe('measurementPolicy', () => {
  it('面积计价随实物单位选既有公式，重量和数量类不猜面积', () => {
    for (const [physicalUnit, mode] of [['PCS', 'PIECE_AREA'], ['SHEET', 'PIECE_AREA'], ['ROLL', 'ROLL_AREA'], ['M', 'LENGTH_AREA'], ['㎡', 'SAME']]) {
      const policy = areaMeasurementPolicy(physicalUnit)!
      expect(policy).toEqual({ physicalUnit, priceUnit: '㎡', mode })
      expect(measurementPolicyError(policy)).toBe('')
    }
    for (const unit of ['KG', 'PIN', 'SET']) expect(areaMeasurementPolicy(unit)).toBeNull()
  })
  it('accepts valid combinations', () => {
    expect(measurementPolicyError({ physicalUnit: 'PCS', priceUnit: 'PCS', mode: 'SAME' })).toBe('')
    expect(measurementPolicyError({ physicalUnit: 'PCS', priceUnit: 'KG', mode: 'PIECE_WEIGHT' })).toBe('')
    expect(measurementPolicyError({ physicalUnit: '㎡', priceUnit: 'KG', mode: 'AREA_WEIGHT' })).toBe('')
    expect(measurementPolicyError({ physicalUnit: 'PCS', priceUnit: 'KG', mode: 'MEASURED_WEIGHT' })).toBe('')
    expect(measurementPolicyError({ physicalUnit: 'G', priceUnit: 'KG', mode: 'GRAM_KILOGRAM' })).toBe('')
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
    expect(measurementPolicyError({ physicalUnit: 'KG', priceUnit: 'KG', mode: 'GRAM_KILOGRAM' })).toBe(
      '实物单位与换算方式不匹配',
    )
  })

  it('narrows units by mode and normalizes invalid values', () => {
    expect(allowedPhysicalUnits('PIECE_AREA')).toEqual(['PCS', 'SHEET'])
    expect(allowedPhysicalUnits('GRAM_KILOGRAM')).toEqual(['G'])
    expect(
      normalizePolicy({ physicalUnit: 'M', priceUnit: 'KG', mode: 'PIECE_AREA' }),
    ).toEqual({ physicalUnit: 'PCS', priceUnit: '㎡', mode: 'PIECE_AREA' })
    expect(
      normalizePolicy({ physicalUnit: 'PCS', priceUnit: 'KG', mode: 'SAME' }),
    ).toEqual({ physicalUnit: 'PCS', priceUnit: 'PCS', mode: 'SAME' })
    expect(
      normalizePolicy({ physicalUnit: 'KG', priceUnit: 'G', mode: 'GRAM_KILOGRAM' }),
    ).toEqual({ physicalUnit: 'G', priceUnit: 'KG', mode: 'GRAM_KILOGRAM' })
  })
})
