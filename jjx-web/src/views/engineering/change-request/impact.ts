import type { ChangeModule, ImpactLevel } from './enums'
import type { ChangeRow } from './types'

/**
 * 影响提示（前端本地推导，dev-20261207-021）。
 * 只提示不阻断；判断"要不要变更"仍由工程人员在页面上决定。
 */
export interface ImpactHint {
  key: string
  level: ImpactLevel
  text: string
}

export function impactHints(modules: ChangeModule[], rows: ChangeRow[]): ImpactHint[] {
  const picked = new Set(modules)
  const hints: ImpactHint[] = []
  const has = (module: ChangeModule) => picked.has(module) && rows.some((row) => row.module === module)

  if (has('BOM')) {
    hints.push({
      key: 'bom',
      level: 'INFO',
      text: 'BOM 将产生新版本；作业规范材料表需要同步，否则打印件与 BOM 不一致。',
    })
  }
  if (has('ROUTING')) {
    hints.push({
      key: 'routing',
      level: 'WARN',
      text: '工艺路线将产生新版本；新增或变更的工序需要同步补作业规范。',
    })
  }
  if (has('FILM')) {
    hints.push({
      key: 'film',
      level: 'WARN',
      text: '菲林按样式出新版本；旧片按切换方式处置，需重新出片并按新片晒版，网版不单独录变更。',
    })
  }
  if (has('DRAWING')) {
    hints.push({ key: 'drawing', level: 'INFO', text: '图纸升版后现行版失效，生产与检验需改用新版本。' })
  }
  if (has('SPEC')) {
    hints.push({ key: 'spec', level: 'INFO', text: '作业规范将产生新版本，打印模板按新版本出。' })
  }
  if (has('BOM') && has('SPEC')) {
    hints.push({ key: 'bom-spec', level: 'WARN', text: 'BOM 与作业规范同一张单变更，需同批生效，避免材料表滞后。' })
  }
  if (has('ROUTING') && has('FILM')) {
    hints.push({ key: 'routing-film', level: 'WARN', text: '新增印刷工序必须同时有对应菲林样式，否则齐套匹配会缺版。' })
  }
  if (has('BOM') && has('ROUTING')) {
    hints.push({ key: 'bom-routing', level: 'INFO', text: '物料与工序同批变更，已在制工单按旧版本领料的要单独确认。' })
  }
  return hints
}

let seq = 0
export function nextRowKey(): string {
  seq += 1
  return `row-${seq}`
}
