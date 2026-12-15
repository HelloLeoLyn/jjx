/** 印刷方式保留旧值；方向和要求使用独立的 printOptions 版本字段。 */
export const PRINT_REQUIREMENT_TAGS = ['打底', '盖面', '遮光', '网点', '渐变'] as const
export interface PrintRequirements { direction: string; tags: string[] }
export function readPrintRequirements(raw?: string | null, legacy = ''): PrintRequirements {
  if (raw) {
    try {
      const data = JSON.parse(raw)
      return { direction: data.direction || '', tags: Array.isArray(data.tags) ? data.tags : [] }
    } catch { /* 旧记录仍按原印法回显，不改写。 */ }
  }
  return { direction: ['正印', '反印'].includes(legacy) ? legacy : '', tags: [] }
}
export function printRequirementsText(raw?: string | null, legacy = '') {
  const value = readPrintRequirements(raw, legacy)
  return [value.direction, ...value.tags].filter(Boolean).join(' / ')
}
export function printMethodText(value?: string | null) {
  return ['正印', '反印'].includes(value || '') ? '' : value || ''
}

export function printDescription(style: { printSide?: string | null; printOptions?: string | null }) {
  return [printMethodText(style.printSide), printRequirementsText(style.printOptions, style.printSide || '')].filter(Boolean).join(' / ') || '—'
}

/** 改印刷方式前承接历史字段中的正反方向，避免旧记录切换方式后丢方向。 */
export function preservePrintDirection(raw?: string | null, legacy = '') {
  if (raw || !['正印', '反印'].includes(legacy)) return raw || ''
  return JSON.stringify(readPrintRequirements(raw, legacy))
}
