/**
 * 格内序号（dev-20261213-017）：一个格放多样东西时每件/每批编 1-99，便于找货。
 *
 * 口径：序号只做找货标识，展示为「库位路径-序号」（如 F区-01架-03层-02格-3）；
 * 不写库存流水、不进批次号、不参与先进先出与成本。唯一性由后端唯一索引兜底，
 * 这里只做前端即时提示，避免提交后才发现撞号。
 */

export const SLOT_MIN = 1
export const SLOT_MAX = 99

/** 一次提交里带格内序号的行：按库位判重 */
export interface SlotTarget {
  locationId?: number | string | null
  slotNo?: number | null
}

/** 1-99 整数；空值表示“不编号”，由调用方单独处理 */
export function isValidSlotNo(value: unknown): boolean {
  if (value == null || value === '') return false
  const slot = Number(value)
  return Number.isInteger(slot) && slot >= SLOT_MIN && slot <= SLOT_MAX
}

/** 展示口径：库位路径-序号；未编号只显示库位，两者都空显示 - */
export function slotLabel(locationName?: string | null, slotNo?: number | null): string {
  const name = (locationName || '').trim()
  const tail = slotNo != null && isValidSlotNo(slotNo) ? String(Number(slotNo)) : ''
  if (name && tail) return `${name}-${tail}`
  if (name) return name
  return tail || '-'
}

/**
 * 行内选号冲突：同一库位重复号，或命中该库位已占用号。
 * 返回提示文案；无冲突返回 null。后端唯一索引仍是最终兜底。
 */
export function firstSlotConflict(
  rows: SlotTarget[],
  usedByLocation: Record<string, number[]> = {}
): string | null {
  const taken = new Set<string>()
  for (const row of rows) {
    if (row.slotNo == null) continue
    if (!isValidSlotNo(row.slotNo)) return `格内序号须为 ${SLOT_MIN}-${SLOT_MAX}（留空=不编号）`
    const slot = Number(row.slotNo)
    const key = `${row.locationId}#${slot}`
    if (taken.has(key)) return `同一库位格内序号 ${slot} 重复，请调整`
    const used = usedByLocation[String(row.locationId)] || []
    if (used.includes(slot)) return `格内序号 ${slot} 已被该格占用，请换号`
    taken.add(key)
  }
  return null
}
