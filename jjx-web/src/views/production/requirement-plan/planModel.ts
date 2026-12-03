import type { RequirementLine, RequirementSummary } from '@/types/production/requirementPlan'

export interface UnitTotals {
  unit: string
  productionQty: number
  purchaseQty: number
}
export interface PlanTotals {
  lineCount: number
  gapLineCount: number
  byUnit: UnitTotals[]
}

export const num = (value?: number | null): number =>
  typeof value === 'number' && Number.isFinite(value) ? value : 0

/** 展示用：去掉无意义的尾随 0，空值显示 —（只做展示，不参与计算）。 */
export function formatQty(value?: number | null): string {
  if (value === null || value === undefined) return '—'
  if (!Number.isFinite(value)) return '—'
  return String(Number(value.toFixed(4)))
}

/** 缺口行：缺口 > 0 才算缺料；0 或负值不作为采购/领料依据。 */
export function hasGap(line: RequirementLine): boolean {
  return num(line.gapQtyApprox) > 0
}

/** 仅把服务端已算好的处理量按同一单位展示，禁止张/克/件混加。 */
export function summarizePlan(lines: RequirementLine[] = []): PlanTotals {
  const units = new Map<string, UnitTotals>()
  for (const line of lines) {
    const unit = line.stockUnit?.trim() || '单位未核实'
    const group = units.get(unit) || { unit, productionQty: 0, purchaseQty: 0 }
    group.productionQty += num(line.makeGapQtyApprox)
    group.purchaseQty += num(line.purchaseGapQtyApprox)
    units.set(unit, group)
  }
  return {
    lineCount: lines.length,
    gapLineCount: lines.filter(hasGap).length,
    byUnit: [...units.values()],
  }
}

export interface PlanRow {
  rowKey: string
  kind: string
  code?: string
  name?: string
  unit?: string | null
  demand?: number | null
  stockOnHand?: number | null
  stockReserved?: number | null
  available?: number | null
  safeStock?: number | null
  productionSupply?: number | null
  purchaseSupply?: number | null
  allocatedStock?: number | null
  allocatedProduction?: number | null
  allocatedPurchase?: number | null
  productionQty?: number | null
  purchaseQty?: number | null
  plannedPurchaseSupply?: number | null
  supplies?: RequirementLine['supplies']
  sources?: RequirementLine['sources']
  warnings?: string[]
  limitations?: string[]
}

/** 成品与物料统一展示；业务数量只读服务端字段，不在页面重算净需求。 */
export function planRows(summary?: RequirementSummary | null): PlanRow[] {
  if (!summary) return []
  const rows: PlanRow[] = []
  const product = summary.productRequirement
  if (product)
    rows.push({
      rowKey: `product:${summary.productId}`,
      kind: '成品',
      code: summary.productCode,
      name: summary.productName,
      unit: summary.productUnit,
      demand: product.demandQuantity,
      stockOnHand: product.stockOnHand,
      stockReserved: product.stockReserved,
      safeStock: product.safeStock,
      available: product.availableForDemand,
      supplies: product.supplies,
      allocatedStock: product.allocatedStock,
      productionSupply: 0,
      purchaseSupply: 0,
      allocatedProduction: 0,
      allocatedPurchase: 0,
      productionQty: product.productionQtyApprox,
      purchaseQty: 0,
    })
  for (const line of summary.lines)
    rows.push({
      rowKey: `material:${line.materialId}`,
      kind: line.make ? '半成品' : '原料/辅料',
      code: line.materialCode,
      name: line.materialName,
      unit: line.stockUnit,
      demand: line.lossAppliedQtyApprox,
      stockOnHand: line.stockOnHand,
      stockReserved: line.stockReserved,
      safeStock: line.safeStock,
      available: line.availableForDemand,
      productionSupply: line.productionSupply,
      purchaseSupply: line.purchaseSupply,
      allocatedStock: line.allocatedStock,
      allocatedProduction: line.allocatedProduction,
      allocatedPurchase: line.allocatedPurchase,
      productionQty: line.makeGapQtyApprox,
      purchaseQty: line.purchaseGapQtyApprox,
      plannedPurchaseSupply: line.plannedPurchaseSupply,
      supplies: line.supplies,
      sources: line.sources,
      warnings: line.warnings,
      limitations: line.limitations,
    })
  return rows
}

/** 只读提示文案：任何入口都不能把试算说成已确认/已占用。 */
export function readOnlyNotice(summary?: RequirementSummary | null): string {
  if (!summary) return '试算结果只读：不写库存、不预留、不生成工单或采购单。'
  if (summary.confirmSupported) return summary.note || '试算结果只读。'
  return summary.note || '确认与持久分配暂未开放：本页仅展示缺口与可得供给，不占用库存。'
}

/** 操作幂等键；getRandomValues支持内网HTTP页面，避免依赖仅安全上下文的randomUUID。 */
export function requestKey(): string {
  const bytes = new Uint8Array(16)
  globalThis.crypto.getRandomValues(bytes)
  return Array.from(bytes, (value) => value.toString(16).padStart(2, '0')).join('')
}
