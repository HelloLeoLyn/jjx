import type { PlanProcurementItem, PlanRow } from '@/api/purchase/planEntry'

/** 一条计划行实际要下单的采购明细：本料 1 条，BOM 组为整组叶物料。 */
export function planProcurementItems(row: PlanRow): PlanProcurementItem[] {
  if (row.procurement?.items?.length) return row.procurement.items
  if (row.procurement?.purchase) return [row.procurement.purchase as PlanProcurementItem]
  return [row as unknown as PlanProcurementItem]
}

export interface PlanGroupItem {
  row: PlanRow
  item: PlanProcurementItem
}

/** 计划行按本次供应商分组；BOM 组可拆到不同供应商，需求仍归属同一组。 */
export interface PlanGroup {
  supplierId: number | null
  supplierName: string
  items: PlanGroupItem[]
  rows: PlanRow[]
  earliestNeedDate?: string
  earliestDeliveryDate?: string
  urgent: boolean
  missingSupplier: boolean
}

export function groupPlanRows(rows: PlanRow[]): PlanGroup[] {
  const map = new Map<string, PlanGroup>()
  for (const row of rows) {
    for (const item of planProcurementItems(row)) {
      if (item.ordered) continue
      const id = item.supplierId ?? (row.procurement?.mode === 'group' ? undefined : row.supplierId)
      const supplierId = id == null ? null : Number(id)
      const key =
        supplierId == null || !Number.isFinite(supplierId) || supplierId <= 0
          ? 'missing'
          : String(supplierId)
      let group = map.get(key)
      if (!group) {
        group = {
          supplierId: key === 'missing' ? null : Number(key),
          supplierName:
            key === 'missing'
              ? '（未指定本次供应商）'
              : item.supplierName || row.supplierName || `供应商 #${key}`,
          items: [],
          rows: [],
          urgent: false,
          missingSupplier: key === 'missing',
        }
        map.set(key, group)
      }
      group.items.push({ row, item })
      if (!group.rows.includes(row)) group.rows.push(row)
      if (row.priority === 'urgent') group.urgent = true
      if (row.needDate && (!group.earliestNeedDate || row.needDate < group.earliestNeedDate)) {
        group.earliestNeedDate = row.needDate
      }
      const delivery = row.procurement?.expectedDeliveryDate || row.needDate
      if (delivery && (!group.earliestDeliveryDate || delivery < group.earliestDeliveryDate))
        group.earliestDeliveryDate = delivery
    }
  }
  return [...map.values()].sort((a, b) => (a.missingSupplier ? 1 : 0) - (b.missingSupplier ? 1 : 0))
}

/** 组内合计数量（按单位展示，不能跨单位相加）。 */
export function groupQtyLabel(group: PlanGroup): string {
  const byUnit = new Map<string, number>()
  for (const { item } of group.items) {
    const unit = item.unit || '—'
    byUnit.set(unit, (byUnit.get(unit) || 0) + Number(item.quantity || 0))
  }
  return [...byUnit.entries()].map(([unit, qty]) => `${Number(qty.toFixed(4))} ${unit}`).join(' / ')
}
