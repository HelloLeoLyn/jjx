/**
 * 印刷链（网版/菲林/样式）前端共用规则（任务码 dev-20261203-022）：
 * 选择/批量加载都走同一套「链 → 行字段」转换，避免两处口径漂移。
 */
export interface PrintChainRow {
  styleId: number
  styleNo: string
  name?: string | null
  colorNo?: string | null
  inkNo?: string | null
  printSide?: string | null
  printOptions?: string | null
  finish?: string | null
  mesh?: number | null
  status?: string | null
  filmId?: number | null
  filmNo?: string | null
  filmName?: string | null
  designFileId?: number | null
  imageFileId?: number | null
  plateId?: number | null
  plateNo?: string | null
  plateStatus?: string | null
  plateUsable?: boolean | null
  platePosition?: string | null
  effectiveVersionId?: number | null
  effectiveVersionNo?: number | null
}

export interface StructureTab {
  value: string
  label: string
}

export function parseChainSnapshot(raw?: string | null): any {
  if (!raw) return null
  try {
    return typeof raw === 'string' ? JSON.parse(raw) : raw
  } catch {
    return null
  }
}

export function snapshotStyles(raw?: string | null): any[] {
  const list = parseChainSnapshot(raw)?.styles
  return Array.isArray(list) ? list : []
}

/** 行内唯一绑定的样式 ID；旧版/多样式/解析失败返回 0。 */
export function boundStyleId(raw?: string | null): number {
  const styles = snapshotStyles(raw)
  return styles.length === 1 ? Number(styles[0]?.styleId) || 0 : 0
}

/** 印序默认名：样式名称，空名回落样式号。 */
export function chainStyleName(row: PrintChainRow): string {
  return String(row.name || '').trim() || String(row.styleNo || '').trim()
}

/** 样式链列表按样式归组：同一产品下每样式只出一行，优先可用版、其次任意版、最后无版。 */
export function pickChainPerStyle(records: PrintChainRow[]): PrintChainRow[] {
  const picked = new Map<number, PrintChainRow>()
  const score = (row: PrintChainRow) =>
    row.plateUsable === true ? 3 : row.plateId ? 2 : row.filmId ? 1 : 0
  for (const row of records || []) {
    const styleId = Number(row?.styleId) || 0
    if (!styleId) continue
    const current = picked.get(styleId)
    if (!current || score(row) > score(current)) picked.set(styleId, row)
  }
  return [...picked.values()]
}

/** 批量加载顺序：样式号升序（自然排序，ST-...-0002 在 0010 前），同号再按名称。 */
export function sortChainsByStyleNo(rows: PrintChainRow[]): PrintChainRow[] {
  return [...(rows || [])].sort((left, right) => {
    const byNo = String(left.styleNo || '').localeCompare(String(right.styleNo || ''), 'zh-Hans-CN', {
      numeric: true,
    })
    if (byNo !== 0) return byNo
    return String(left.name || '').localeCompare(String(right.name || ''), 'zh-Hans-CN')
  })
}

/** 版位 → 结构页签；版位是自由文本，按标签精确匹配或包含匹配，匹配不到返回空串。 */
export function structureTabForPosition(position: string | null | undefined, tabs: StructureTab[]): string {
  const text = String(position || '').trim()
  if (!text) return ''
  const exact = tabs.find((tab) => tab.label === text)
  if (exact) return exact.value
  const partial = tabs.find((tab) => tab.label && text.includes(tab.label))
  return partial?.value || ''
}

/**
 * 一条链 → 印刷行字段（任务码 dev-20261207-004：路线印刷行只选样式）。
 * 有档案时保留 FILM 形状供旧消费方读取；无档案样式也可绑定，写 STYLE 快照，
 * 提交/审批时由后端按样式冻结菲林版本。requirements 保留既有目数/张力/位置；
 * processName 仅在该行为空或仍等于上一个样式名时替换，手填名不覆盖。
 */
export function buildChainFields(
  row: PrintChainRow,
  requirements?: string | null,
  processName?: string | null,
  currentStyleName?: string | null,
  options: { autoName?: boolean } = {}
): Record<string, any> | null {
  if (!row?.styleId) return null
  const style = {
    styleId: row.styleId,
    styleNo: row.styleNo,
    imageFileId: row.imageFileId ?? null,
    name: row.name ?? null,
    colorNo: row.colorNo ?? null,
    inkColor: row.colorNo ?? '',
    printSide: row.printSide ?? null,
    finish: row.finish ?? null,
    mesh: row.mesh ?? null,
  }
  const binding: Record<string, any> = row.filmId
    ? {
        model: 'FILM',
        filmId: row.filmId,
        filmNo: row.filmNo ?? null,
        filmName: row.filmName ?? null,
        designFileId: row.designFileId ?? null,
        styles: [style],
      }
    : { model: 'STYLE', styles: [style] }
  let parsed: any = {}
  try {
    parsed = requirements ? JSON.parse(requirements) : {}
  } catch {
    parsed = {}
  }
  const nextRequirements: any = parsed && typeof parsed === 'object' ? parsed : {}
  nextRequirements.styles = [{ styleId: row.styleId, styleNo: row.styleNo, inkColor: row.colorNo ?? '' }]
  if (row.mesh && nextRequirements.meshMin == null && nextRequirements.meshMax == null) {
    nextRequirements.meshMin = row.mesh
    nextRequirements.meshMax = row.mesh
  }
  const fields: Record<string, any> = {
    filmId: row.filmId,
    filmStyleJson: JSON.stringify(binding),
    printRequirements: JSON.stringify(nextRequirements),
    defaultPlateId: row.plateId ?? null,
    defaultPlateNo: row.plateNo ?? '',
    defaultFrameNo: '',
    artworkVersionId: null,
    artworkNo: '',
    artworkName: '',
    artworkVersionNo: '',
  }
  const name = String(processName || '').trim()
  const previous = String(currentStyleName || '').trim()
  const autoName = chainStyleName(row)
  if (options.autoName !== false && (!name || (previous && name === previous))) fields.processName = autoName
  return fields
}

/** 清空链时，若印序仍是上一个样式名则一并清空；手填名保留。 */
export function clearChainFields(rawStyleName?: string | null, processName?: string | null): Record<string, any> {
  const fields: Record<string, any> = {
    filmId: null,
    filmStyleJson: null,
    defaultPlateId: null,
    defaultPlateNo: '',
    defaultFrameNo: '',
    artworkVersionId: null,
    artworkNo: '',
    artworkName: '',
    artworkVersionNo: '',
  }
  const name = String(processName || '').trim()
  const autoName = String(rawStyleName || '').trim()
  if (name && autoName && name === autoName) fields.processName = ''
  return fields
}

/** 印刷方式下拉选项（与菲林色版行一致）。 */
export const PRINT_METHOD_OPTIONS = ['丝印', '柯印', '烫金'] as const

/** 色版行带出到印刷工序行的只读字段；没有对应值时返回空串/undefined。 */
export interface StylePrintFields {
  printMethod: string
  printOptions: string
  mesh?: number
  remark: string
  effectiveVersionNo?: number
}

/** 色版行 → 印刷行补充字段（名称/色号/绑定由 buildChainFields 处理）。 */
export function buildStylePrintFields(row: PrintChainRow): StylePrintFields {
  const mesh = Number(row.mesh)
  const versionNo = Number(row.effectiveVersionNo)
  return {
    printMethod: row.printSide ?? '',
    printOptions: row.printOptions ?? '',
    mesh: Number.isFinite(mesh) && mesh > 0 ? mesh : undefined,
    remark: row.finish ?? '',
    effectiveVersionNo: Number.isFinite(versionNo) && versionNo > 0 ? versionNo : undefined,
  }
}

/** 行快照里的冻结版本身份；草稿/历史 FILM 快照返回 null。 */
export function snapshotVersion(raw?: string | null): { versionId: number; versionNo: number } | null {
  const snapshot = parseChainSnapshot(raw)
  if (!snapshot || snapshot.model !== 'FILM_VERSION') return null
  const versionId = Number(snapshot.versionId) || 0
  const versionNo = Number(snapshot.versionNo) || 0
  return versionId > 0 && versionNo > 0 ? { versionId, versionNo } : null
}
