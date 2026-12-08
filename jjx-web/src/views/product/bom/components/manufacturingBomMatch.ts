import type { EngineeringBomItem, ManufacturingScheme } from '@/types/product/bom'

/**
 * 生产BOM 自动匹配（dev-20261208-157）
 * 只做“选哪份方案 / 内容是否一致”的判断，不写库、不改已保存方案。
 */

const APPROVED = 3

const score = (option: ManufacturingScheme): number =>
  (option.isPrimary ? 4 : 0) + (option.isCurrent ? 2 : 0) + (Number(option.approveStatus) === APPROVED ? 1 : 0)

/** 命中优先级：主方案 → 当前版本 → 已批准 → 生效日期最新；同分保持原顺序。 */
export function pickBestScheme(options: ManufacturingScheme[] | null | undefined): ManufacturingScheme | null {
  const list = (options || []).filter((option) => Number(option.bomId) > 0)
  if (!list.length) return null
  return [...list].sort((a, b) => {
    const diff = score(b) - score(a)
    if (diff) return diff
    return String(b.effectiveDate || '').localeCompare(String(a.effectiveDate || ''))
  })[0]
}

/** 候选方案表里的“匹配原因”文案。 */
export function schemeMatchReason(option: ManufacturingScheme): string {
  if (option.isPrimary) return '主方案'
  if (option.isCurrent) return '当前版本'
  if (Number(option.approveStatus) === APPROVED) return '已批准'
  return '历史版本'
}

const round = (value: unknown): number => {
  const number = Number(value)
  return Number.isFinite(number) ? Math.round(number * 10000) / 10000 : 0
}

/**
 * 投入行业务指纹：只比影响用量的字段（物料/数量/单位/跳距/每跳片数/模数/基数/损耗率），
 * 忽略备注、展示名、行序等不改变用量的内容。
 */
export function itemsFingerprint(items: EngineeringBomItem[] | null | undefined): string {
  const rows = (items || []).map((item) => [
    Number(item.materialId) || 0,
    round(item.quantity),
    String(item.unit || ''),
    round(item.pitchMm),
    round(item.pcsPerPitch),
    round(item.moduleQty),
    round(item.baseQty),
    round(item.lossRate),
  ])
  rows.sort((a, b) => JSON.stringify(a).localeCompare(JSON.stringify(b)))
  return JSON.stringify(rows)
}
