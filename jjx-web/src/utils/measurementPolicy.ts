import type { MeasurementMode, MeasurementPolicy } from '@/types/inventory/measurement'
import { MeasurementModeEnum } from '@/enums/inventory/MeasurementEnum'

/** 面积计价的既有换算方式；公斤/套/针等单位不能按尺寸直接折算面积。 */
export function areaMeasurementPolicy(physicalUnit: string): MeasurementPolicy | null {
  let mode: MeasurementMode
  switch (physicalUnit) {
    case 'PCS':
    case 'SHEET': mode = MeasurementModeEnum.PIECE_AREA.value; break
    case 'ROLL': mode = MeasurementModeEnum.ROLL_AREA.value; break
    case 'M': mode = MeasurementModeEnum.LENGTH_AREA.value; break
    case '㎡': mode = MeasurementModeEnum.SAME.value; break
    default: return null
  }
  return { physicalUnit, priceUnit: '㎡', mode }
}

/** 与后端 MeasurementPolicy 保持一致的合法组合（单位码取自 sys_dict unit）。 */
const PCS_LIKE = ['PCS', 'SHEET', 'SET', 'PIN']
const ALL_UNITS = ['M', '㎡', 'PCS', 'KG', 'G', 'ROLL', 'SHEET', 'SET', 'PIN']

export interface ModeRule {
  physical: string[]
  price: string[]
}

export function modeRule(mode: MeasurementMode | undefined): ModeRule {
  switch (mode) {
    case 'PIECE_AREA':
      return { physical: ['PCS', 'SHEET'], price: ['㎡'] }
    case 'LENGTH_AREA':
      return { physical: ['M'], price: ['㎡'] }
    case 'ROLL_AREA':
      return { physical: ['ROLL'], price: ['㎡'] }
    case 'PIECE_WEIGHT':
      return { physical: PCS_LIKE, price: ['KG'] }
    case 'AREA_WEIGHT':
      return { physical: ['㎡'], price: ['KG'] }
    case 'ROLL_WEIGHT':
      return { physical: ['ROLL'], price: ['KG'] }
    case 'PIECE_AREA_WEIGHT':
      return { physical: ['PCS', 'SHEET'], price: ['KG'] }
    case 'GRAM_KILOGRAM':
      return { physical: ['G'], price: ['KG'] }
    case 'MEASURED_WEIGHT':
      return { physical: ALL_UNITS.filter((unit) => unit !== 'KG'), price: ['KG'] }
    case 'SAME':
    default:
      return { physical: ALL_UNITS, price: ALL_UNITS }
  }
}

export function allowedPhysicalUnits(mode: MeasurementMode | undefined): string[] {
  return modeRule(mode).physical
}

export function allowedPriceUnits(
  mode: MeasurementMode | undefined,
  physicalUnit: string | undefined,
): string[] {
  if (mode === 'SAME') return physicalUnit ? [physicalUnit] : ALL_UNITS
  return modeRule(mode).price
}

/** 返回空字符串表示合法；否则返回可直接展示的原因。 */
export function measurementPolicyError(
  policy: Partial<MeasurementPolicy> | null | undefined,
): string {
  if (!policy) return ''
  if (!policy.physicalUnit || !policy.priceUnit || !policy.mode) {
    return '请选择实物单位、计价单位和换算方式'
  }
  if (!allowedPhysicalUnits(policy.mode).includes(policy.physicalUnit)) {
    return '实物单位与换算方式不匹配'
  }
  if (!allowedPriceUnits(policy.mode, policy.physicalUnit).includes(policy.priceUnit)) {
    return '计价单位与换算方式不匹配'
  }
  return ''
}

/** 选择换算方式后把不合法的单位纠正到该方式允许的第一个值。 */
export function normalizePolicy(policy: MeasurementPolicy): MeasurementPolicy {
  const physical = allowedPhysicalUnits(policy.mode)
  const physicalUnit = physical.includes(policy.physicalUnit) ? policy.physicalUnit : physical[0]
  const prices = allowedPriceUnits(policy.mode, physicalUnit)
  const priceUnit = prices.includes(policy.priceUnit) ? policy.priceUnit : prices[0]
  return { ...policy, physicalUnit, priceUnit }
}
