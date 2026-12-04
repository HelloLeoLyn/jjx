/**
 * 工程图片文件名 → 工程技术资料类型（dev-20261204-004）。
 *
 * 规则：归一化文件名后，用「类型中文名 + 类型编码 + 英文别名」做包含匹配；
 * 多个命中取最长别名（DIE_PARAMETER 优先于 DIE）；二字英文短码不参与裸匹配，避免 TEST 命中 ST。
 * 识别不出返回空串，由操作人员手工选择；不猜、不默认第一项。
 */
export interface EngineeringDocTypeOption {
  /** 类型编码（后端 sys_attachment_type.type_code） */
  code?: string
  /** 类型名称 */
  name?: string
}

const ALIASES: Record<string, string[]> = {
  STRUCTURE_DRAWING: ['STRUCTURE', 'STRUCT', 'OUTLINE', '外形尺寸', '外形'],
  OUTLINE_DRAWING: ['OUTLINE'],
  PANEL_DRAWING: ['PANEL', 'PNL'],
  CIRCUIT_DRAWING: ['CIRCUIT', 'CIR'],
  ASSEMBLY_DRAWING: ['ASSEMBLY', 'ASM'],
  PACKAGING_DRAWING: ['PACKAGING', 'PACK'],
  MOLD_DRAWING: ['MOLD', 'MLD'],
  DIE_DRAWING: ['DIEDRAWING', 'DIECUT', 'DIEPARAMETER', '刀模参数'],
  DIE_PARAMETER_DRAWING: ['DIEPARAMETER', 'DIEPARAM'],
  CONFIRM_DRAWING: ['CONFIRM', 'CFM'],
  FILM: ['FILM', 'FLM'],
  PRINT_GUIDE: ['PRINTGUIDE', 'PRINTGUIDANCE'],
  COLOR_CHECK: ['COLORCHECK', 'COLORSEPARATION'],
  WORK_INSTRUCTION: ['WORKINSTRUCTION'],
  PROCESS_ROUTE: ['PROCESSROUTE', 'ROUTING'],
  PRINTING_PROCESS: ['PRINTINGPROCESS'],
  INK_MIXING_RECORD: ['INKMIXING', 'INKRECORD'],
  ENGINEERING_DRAWING: ['ENGINEERINGDRAWING'],
  BOM: ['BOM'],
}

function normalize(fileName: string): string {
  return (fileName || '')
    .replace(/\.[^.]+$/, '')
    .replace(/[（）()【】\[\]{}]/g, '')
    .replace(/[\s_\-—.·/\\]+/g, '')
    .replace(/[Ａ-Ｚａ-ｚ０-９]/g, (ch) => String.fromCharCode(ch.charCodeAt(0) - 0xfee0))
    .toUpperCase()
}

export function classifyEngineeringFile(
  fileName: string,
  types: EngineeringDocTypeOption[]
): string {
  const text = normalize(fileName)
  if (!text || !types.length) return ''
  let bestKey = ''
  let bestLength = 0
  for (const type of types) {
    const key = type.code || ''
    if (!key) continue
    const candidates = [type.name || '', key, ...(ALIASES[key] || [])]
    for (const candidate of candidates) {
      const alias = normalize(candidate)
      if (alias.length < 2) continue
      // 纯英文两字短码不做裸匹配；中文二字允许（如「面板」）。
      if (/^[A-Z]+$/.test(alias) && alias.length < 3) continue
      if (!text.includes(alias)) continue
      if (alias.length > bestLength) {
        bestKey = key
        bestLength = alias.length
      }
    }
  }
  return bestKey
}
