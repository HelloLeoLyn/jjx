import type { ProjectMaterial, ProductWorkSpec } from '@/api/product/workSpec'
import { flattenedBom, projectMaterialFromBom } from './docset'

/** 弹窗表格一行：BOM 材料行 + 是否已在当前项目材料中。 */
export interface BomImportRow {
  index: number
  key: string
  row: Record<string, any>
  existingIndex: number | null
}

export interface BomImportMergeOptions {
  overwriteExisting?: boolean
  spec?: ProductWorkSpec
}

/** 与后端 ProductWorkSpecService.sameMaterial 同口径：材料编码优先，其次材料ID。 */
export function sameProjectMaterial(
  existing: Record<string, any>,
  bomRow: Record<string, any>
): boolean {
  const code = String(existing?.materialCode ?? '')
  if (code) {
    return (
      code === String(bomRow?.materialCode ?? '') &&
      (existing?.materialId == null ||
        String(existing.materialId) === String(bomRow?.materialId ?? ''))
    )
  }
  return (
    existing?.materialId != null &&
    String(existing.materialId) === String(bomRow?.materialId ?? '')
  )
}

/** 展平 BOM 明细并标记当前项目材料中已存在的行。 */
export function buildBomImportRows(
  bomItems: Record<string, any>[] | null | undefined,
  currentMaterials: Record<string, any>[] | null | undefined
): BomImportRow[] {
  const current = currentMaterials || []
  return flattenedBom(bomItems || []).map((row, index) => {
    const existingIndex = current.findIndex((item) => sameProjectMaterial(item, row))
    return {
      index,
      key:
        row.itemId != null
          ? `item-${row.itemId}`
          : `row-${index}-${String(row.materialId ?? '')}-${String(row.materialCode ?? '')}`,
      row,
      existingIndex: existingIndex >= 0 ? existingIndex : null,
    }
  })
}

/** 默认只勾选当前项目材料中尚未纳入的 BOM 行。 */
export function defaultBomImportSelection(rows: BomImportRow[]): Set<number> {
  return new Set(rows.filter((row) => row.existingIndex === null).map((row) => row.index))
}

/**
 * 只把选中的 BOM 行并入项目材料：
 * - 新行追加到末尾，项目组跟随 BOM 行；
 * - 已存在行仅在明确选择覆盖时更新 BOM 字段，手工 params、
 *   刀模位置、项目分组和行顺序保留；默认跳过。
 */
export function mergeBomImportMaterials(
  currentMaterials: ProjectMaterial[],
  selectedBomRows: Record<string, any>[],
  options: BomImportMergeOptions = {}
): ProjectMaterial[] {
  const source = currentMaterials || []
  const merged: ProjectMaterial[] = source.map((row) => ({ ...row }))
  for (const bomRow of selectedBomRows || []) {
    const existingIndex = source.findIndex((row) => sameProjectMaterial(row, bomRow))
    if (existingIndex >= 0) {
      if (options.overwriteExisting !== true) continue
      const existing = source[existingIndex]
      const fromBom = projectMaterialFromBom(bomRow, existingIndex)
      merged[existingIndex] = {
        ...fromBom,
        processId: existing.processId,
        processName: existing.processName,
        icon: existing.icon,
        params: existing.params,
        dieLocation: existing.dieLocation,
        sortOrder: existing.sortOrder,
      }
      continue
    }
    merged.push(projectMaterialFromBom(bomRow, merged.length, options.spec))
  }
  return merged
}

/** 当前项目材料中已不在所选 BOM 版本里的行，仅用于提示，不自动删除。 */
export function projectMaterialsMissingFromBom(
  currentMaterials: ProjectMaterial[],
  bomItems: Record<string, any>[] | null | undefined
): ProjectMaterial[] {
  const bomRows = flattenedBom(bomItems || [])
  return (currentMaterials || []).filter(
    (row) => !bomRows.some((bomRow) => sameProjectMaterial(row, bomRow))
  )
}

/** 按创建时间、BOM ID 倒序，最新版本排在最前（作为弹窗默认版本）。 */
export function sortBomVersionsLatestFirst<
  T extends { createTime?: string | null; bomId?: number | null },
>(versions: T[]): T[] {
  return [...(versions || [])].sort((a, b) => {
    const time = String(b.createTime || '').localeCompare(String(a.createTime || ''))
    if (time !== 0) return time
    return Number(b.bomId || 0) - Number(a.bomId || 0)
  })
}
