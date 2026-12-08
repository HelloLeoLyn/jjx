import type { PurchaseEntryItem } from '@/api/purchase/orderEntry'

/**
 * 按卷采购且必须用每卷长度换算时，行内缺该值即为待补（dev-20261208-138）。
 * 判定与后端 MeasurementCalculator 一致：按卷算面积/重量，或卷数需先换算成米。
 */
export function needsRollLength(
  item: Pick<PurchaseEntryItem, 'purchaseUnit' | 'rollLengthM' | 'measurementPolicy' | 'measurementSnapshot'>
): boolean {
  let policy = item.measurementPolicy || undefined
  if (item.measurementSnapshot) {
    try {
      policy = JSON.parse(item.measurementSnapshot)?.policy || policy
    } catch {
      // 快照损坏时退回档案策略
    }
  }
  if (!policy) return false
  const rollByAreaOrWeight = policy.mode === 'ROLL_AREA' || policy.mode === 'ROLL_WEIGHT'
  const rollToMeter = item.purchaseUnit === 'ROLL' && policy.physicalUnit === 'M'
  return (rollByAreaOrWeight || rollToMeter) && !(Number(item.rollLengthM) > 0)
}