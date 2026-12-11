import type { InkUsage } from '@/api/engineering/inkUsage'
import type { InkBatch } from '@/api/engineering/inkBatch'
import { printingColor, printingRowName, printingStyleImageIds } from './workSpecProcessRows'
import { attachmentApi } from '@/api/system/attachment'
import { attachmentRefApi } from '@/api/system/attachmentRef'
import { standardProcessApi } from '@/api/product/standardProcess'
import { ProcessCategoryEnum } from '@/enums/product'
import {
  productFileCategoryLabel,
  engineeringDocumentTypeLabel,
} from '@/components/product/productFileCategories'
import { typeBelongsToCategory } from '@/components/attachment/useAttachmentDocTypes'
import {
  DrawingCurrentFlagEnum,
  DrawingReleaseFlagEnum,
  DrawingFileRoleEnum,
} from '@/enums/product/drawing'
import {
  productWorkSpecApi,
  normalizeWorkSpec,
  type ProductWorkSpec,
  type ProjectMaterial,
  nestProjectMaterials,
  type DieLocationMap,
} from '@/api/product/workSpec'
import { productBomApi } from '@/api/product/bom'
import { productRouteApi } from '@/api/product/routing'
import { engineeringResourceApi } from '@/api/engineering/resource'
import type { FileImage } from '@/components/product/productFilePreviewUtils'
import { composeMaterialSpec, isZeroSpec, plainText } from '@/utils/materialSpec'
import { bomGroupRows } from '@/utils/bomGroups'
import { materialModeRows, type MaterialModeData } from './workSpecMaterialMode'
import {
  parseSnapshotStrict,
  parseDocsetSnapshot,
  sectionForDocumentType,
  detectFileKind,
  buildVersionFiles,
  snapshotFileToDocFile,
  snapshotWarnings,
  type DocFile,
} from './versionDocset'
export { renderFile, type FileImage } from '@/components/product/productFilePreviewUtils'
export type { DocFile } from './versionDocset'
export { snapshotFileToDocFile } from './versionDocset'

export const documentSections = [
  { key: 'customer', label: '客供资料', note: '客供稿 · 客户确认样品' },
  { key: 'sample', label: '样品', note: '样品实物照片' },
  { key: 'spec', label: '产品作业规范', note: '材料 · 流程 · 结构图' },
  { key: 'print', label: '印刷规范', note: '印刷明细 · 整组备注 · 印刷指导图' },
  { key: 'atlas', label: '工程图集', note: '结构图 · 面板图 · 线路图等' },
  { key: 'ink', label: '油墨调配记录表', note: '有工单：实际用墨 · 无工单：色号需求' },
  { key: 'color', label: '分色检查表', note: '规范 · 面板菲林分色 · 线路 · 刀模治具' },
  { key: 'other', label: '其他资料', note: '未分类 · 其它资料' },
]

export function isEngineeringFile(file: DocFile): boolean {
  // 图种退役后以二级类型分栏（atlas）为准；无类型的旧数据不得默认落工程图集。
  return file.productFile && (!!file.drawingNo || file.section === 'atlas')
}
/**
 * 结构图（dev-20261211-027）：新数据按二级类型 ENG_STR；历史数据可能是 STRUCTURE_DRAWING
 * 或只有中文图种「结构图」。判定口径与作业规范结构图选择一致。
 */
export function isStructureDrawingFile(file: Pick<DocFile, 'documentType' | 'category'>): boolean {
  return (
    file.documentType === 'ENG_STR' ||
    file.documentType === 'STRUCTURE_DRAWING' ||
    file.category === '结构图'
  )
}
/** 正式打印按文件下发集合准入；补入的未下发成员不得混入。历史快照自带当时集合。 */
export function canPrintDocumentFile(file: DocFile): boolean {
  if (file.printSelected === false) return false
  if (file.draftManaged) return file.kind !== 'other'
  return (
    file.kind !== 'other' &&
    (!isEngineeringFile(file) ||
      !!file.published ||
      (!!file.drawingNo &&
        file.section !== 'other' &&
        file.isCurrent === DrawingCurrentFlagEnum.CURRENT.value &&
        file.released === DrawingReleaseFlagEnum.RELEASED.value))
  )
}
export interface PrintRule {
  module: string
  position: number
}

const PRINT_MODULE_RANK: Record<string, number> = {
  ATLAS: 0,
  PRINT_SPEC: 1,
  WORK_SPEC: 2,
  CUSTOMER: 3,
}

/**
 * 打印顺序（dev-20261210-030）：按图片类型的“打印模块 + 模块内位置”排；
 * 无规则的旧类型排最后，同位置保持录入顺序；发布快照仍按冻结的清单顺序。
 */
export function orderedPrintFiles(
  files: DocFile[],
  keys: string[],
  rules?: Record<string, PrintRule>
): DocFile[] {
  const byKey = new Map(files.map((file) => [file.key, file]))
  const selected = [...new Set(keys)]
    .map((key) => byKey.get(key))
    .filter((file): file is DocFile => !!file && canPrintDocumentFile(file))
  if (files.some((file) => file.published && typeof file.printSelected === 'boolean'))
    return selected.sort((a, b) => files.indexOf(a) - files.indexOf(b))
  if (!rules) return selected
  const rank = (file: DocFile) => {
    const rule = file.documentType ? rules[file.documentType] : undefined
    return rule ? PRINT_MODULE_RANK[rule.module] ?? 9 : 9
  }
  const position = (file: DocFile) => {
    const rule = file.documentType ? rules[file.documentType] : undefined
    return rule?.position ?? Number.MAX_SAFE_INTEGER
  }
  return selected
    .map((file, index) => ({ file, index }))
    .sort(
      (a, b) =>
        rank(a.file) - rank(b.file) ||
        position(a.file) - position(b.file) ||
        a.index - b.index
    )
    .map((item) => item.file)
}
/** 一个图纸版本仅默认选打印件；没有打印件时才允许可预览的原稿。 */
export function defaultDocumentFiles(files: DocFile[]): DocFile[] {
  return files.filter((file) => {
    if (!canPrintDocumentFile(file)) return false
    if (file.draftManaged || typeof file.printSelected === 'boolean') return true
    // 分色检查表以工程录入的电子表为主；历史附件不默认选中，避免重复打印。
    if (file.section === 'color') return false
    // 未分类文件不默认进工程图集，也不默认勾选打印
    if (file.section === 'other') return false
    if (!isEngineeringFile(file)) return true
    // 发布版本清单里的图纸即「当时已发布集合」，不受当前工作态现行/下发标记过滤（dev-20261013-009）。
    if (file.published) return true
    if (
      !file.drawingNo ||
      file.isCurrent !== DrawingCurrentFlagEnum.CURRENT.value ||
      file.released !== DrawingReleaseFlagEnum.RELEASED.value
    )
      return false
    if (file.fileRole === DrawingFileRoleEnum.PRINT.value) return true
    return (
      file.fileRole === DrawingFileRoleEnum.ORIGINAL.value &&
      !files.some(
        (other) =>
          canPrintDocumentFile(other) &&
          other.productFile &&
          other.drawingNo === file.drawingNo &&
          other.version === file.version &&
          other.fileRole === DrawingFileRoleEnum.PRINT.value
      )
    )
  })
}
export function documentFileCaption(file: DocFile): string {
  const parts = file.name ? [file.name] : []
  if (file.drawingNo) parts.push(file.drawingNo)
  if (file.version) parts.push(`版本 ${file.version}`)
  // 发布版本清单未记录现行/下发快照，不臆造状态标签（dev-20261013-009）。
  if (file.draftManaged) parts.unshift('草稿')
  if (isEngineeringFile(file) && !file.published && !file.draftManaged) {
    if (!file.drawingNo) parts.unshift('待归集')
    if (file.isCurrent !== DrawingCurrentFlagEnum.CURRENT.value) parts.unshift('非现行')
    if (file.released !== DrawingReleaseFlagEnum.RELEASED.value) parts.unshift('未下发')
  }
  return parts.join(' · ')
}
export interface InkColorRequirement { processName: string; colorNo: string }
export interface InkPrintData {
  orderId?: number
  usages?: InkUsage[]
  requirements?: InkColorRequirement[]
  totalGrams?: string
}
/** 仅展示印刷行已有的有效色号；历史优先使用冻结印刷快照，不查询当前油墨罐。 */
export function inkColorRequirements(items: Record<string, any>[] = [], inheritedMajor = ''): InkColorRequirement[] {
  return items.flatMap(row => {
    const major = row.majorCategory || inheritedMajor
    const own = major === 'PRINT' && !row.children?.length
      ? (printingColor(row) || '未记录色号').split(' / ').map(colorNo => ({ processName: row.processName || row.name || '印刷', colorNo: colorNo || '未记录色号' }))
      : []
    return [...own, ...inkColorRequirements(row.children || [], major)]
  })
}
/** 用墨克数最多三位小数；以整数毫克求和，避免浮点累计误差。 */
export function inkUsageTotal(records: InkUsage[]): string {
  const milligrams = records.reduce((sum, row) => sum + BigInt(Math.round(Number(row.grams) * 1000)), 0n)
  return `${milligrams / 1000n}.${String(milligrams % 1000n).padStart(3, '0')}`
}

/** 按文本换行预算分页，给长罐号/色号/登记人留足空间；不截断业务字段。 */
function inkRowPages<T>(rows: T[], cells: (row: T) => [unknown, number][]): T[][] {
  const pages: T[][] = [[]]
  let units = 0
  for (const row of rows) {
    const height = 2 + Math.max(1, ...cells(row).map(([value, width]) => {
      const textUnits = Array.from(String(value ?? '')).reduce((sum, char) => sum + (/[^\x00-\x7f]/.test(char) ? 2 : 1), 0)
      return Math.ceil(textUnits / width)
    }))
    if (units + height > 42 && pages[pages.length - 1].length) { pages.push([]); units = 0 }
    pages[pages.length - 1].push(row)
    units += height
  }
  return pages
}

export interface DocsetData extends MaterialModeData {
  inkRecords?: InkBatch[]
  inkUsage?: { orderId: number; records: InkUsage[] }
  published?: boolean
  product: Record<string, any>
  bom: Record<string, any>
  routing: Record<string, any>
  workSpec: ProductWorkSpec
  files: DocFile[]
  /** 图片类型 → 打印模块/位置；来自资料类型字典（dev-20261210-030）。 */
  printRules?: Record<string, PrintRule>
  warnings: string[]
  unavailableSections?: Record<string, string>
}

export interface DocPage {
  inkData?: InkPrintData
  inkRecords?: import('@/api/engineering/inkBatch').InkBatch[]
  flowHtml?: string
  flowPending?: boolean
  key: string
  section: string
  title: string
  kind: 'spec' | 'spec-details' | 'print' | 'color' | 'image' | 'empty' | 'flow' | 'ink'
  rows?: Record<string, any>[]
  groups?: {
    label: string
    symbol: string
    rows: Record<string, any>[]
    value?: string
    capacity?: number
    remark?: string
    /** 印刷规范每组表后图区（dev-20261210-030）；旧字段保留兼容。 */
    printImage?: FileImage
    colorImage?: FileImage
    /** 图区列表（dev-20261211-018）：主图在首位，其后按本页印序行出各自色版图。 */
    plates?: { url: string; caption: string }[]
  }[]
  showFilm?: boolean
  image?: FileImage
  file?: DocFile
  continuation?: number
  engineeringNotes?: string
  diePositionRows?: string[]
  changeLines?: PaperTextLine[]
  detailLines?: PaperTextLine[]
  emptyMessage?: string
}

/** 色号占两行；色样至少占三行，原料超过时继续向下排。 */
export function inkRecordRowCount(record?: InkBatch): number {
  const sample = `${record?.colorSample || ''} ${record?.colorSampleNote || ''}`
  const sampleRows = Math.max(3, Math.ceil(inkTextUnits(sample) / 18) + 1)
  return Math.max(2 + sampleRows, record?.materials?.length || 0)
}

function inkTextUnits(value: string): number {
  return Array.from(value).reduce((sum, char) => sum + (/[^\x00-\x7f]/.test(char) ? 2 : 1), 0)
}

function inkRecordHeightMm(record: InkBatch): number {
  const materialMm = (record.materials || []).reduce((sum, item) =>
    sum + 5 * Math.max(1, Math.ceil(inkTextUnits(item.name || '') / 24)), 0)
  return 11 + Math.max(inkRecordRowCount(record) * 5, materialMm)
}

/** 油墨表按实际原料行高顺排；超过纸张可用高度时才续页。 */
export function inkRecordPages(records: InkBatch[]): InkBatch[][] {
  const pages: InkBatch[][] = [[]]
  let usedMm = 0
  const pageMm = 235
  for (const record of records) {
    const materials = record.materials || []
    const parts: InkBatch[] = []
    if (!materials.length) parts.push({ ...record, materials: [] })
    else {
      let chunk: typeof materials = []
      for (const item of materials) {
        const candidate = { ...record, materials: [...chunk, item] }
        if (chunk.length && inkRecordHeightMm(candidate) > pageMm) {
          parts.push({ ...record, materials: chunk })
          chunk = [item]
        } else chunk.push(item)
      }
      if (chunk.length) parts.push({ ...record, materials: chunk })
    }
    for (const part of parts) {
      const heightMm = inkRecordHeightMm(part)
      if ((usedMm + heightMm > pageMm || pages[pages.length - 1].length >= 5) && pages[pages.length - 1].length) {
        pages.push([])
        usedMm = 0
      }
      pages[pages.length - 1].push(part)
      usedMm += heightMm
    }
  }
  return pages
}
export interface PaperTextLine {
  text: string
  color?: string
}

/** 固定区域按中文字符宽度保守折行，超出内容另起附页，避免CSS裁掉数据。 */
function paperLines(value: string, width: number): string[] {
  return value.split(/\r?\n/).flatMap((paragraph) => {
    const result: string[] = []
    let line = '',
      used = 0
    for (const char of Array.from(paragraph)) {
      const size = char.charCodeAt(0) < 128 ? 0.6 : 1
      if (used + size > width) {
        result.push(line)
        line = ''
        used = 0
      }
      line += char
      used += size
    }
    result.push(line)
    return result
  })
}
export function dieLocationKey(row: Record<string, any>): string {
  return [row?.materialCode, row?.layer, row?.processName]
    .map((value) => String(value ?? '').trim())
    .join('|')
}
export function dieLocationLabel(row: Record<string, any>): string {
  const extra = [row?.layer, row?.processName]
    .map((value) => String(value ?? '').trim())
    .filter(Boolean)
    .join(' / ')
  const base = String(row?.materialName ?? row?.materialCode ?? '').trim() || '-'
  return extra ? `${base}（${extra}）` : base
}
export function flattenedBom(items?: Record<string, any>[] | null): Record<string, any>[] {
  return flatten(items || [])
}
const materialSourceFields = [
  'materialId',
  'materialCode',
  'materialName',
  'processId',
  'processName',
  'specification',
  'quantity',
  'unit',
  'moduleQty',
  'baseQty',
  'split',
  'widthMm',
  'lengthMm',
] as const
export function projectMaterialFromBom(
  row: Record<string, any>,
  index: number,
  spec?: ProductWorkSpec
): ProjectMaterial {
  return {
    materialId: row.materialId,
    materialCode: row.materialCode || '',
    materialName: row.materialName || '',
    processId: row.processId,
    processName: row.processName || '',
    specification: isZeroSpec(String(row.specification ?? '').trim())
      ? ''
      : row.specification || '',
    params: '',
    widthMm: row.widthMm,
    lengthMm: row.lengthMm,
    quantity: Number(row.quantity || 0),
    unit: row.unit || '',
    dieLocation:
      spec?.dieLocation[dieLocationKey(row)] || spec?.dieLocationText?.split(/\r?\n/)[index] || '',
    sortOrder: index,
    moduleQty: row.moduleQty,
    baseQty: row.baseQty,
    split: row.split,
    sourceBom: Object.fromEntries(materialSourceFields.map((key) => [key, String(row[key] ?? '')])),
  }
}
/** 打印序号：按项目组顺序编号 1、2、3…，组内每行带同一个号，仅组首行渲染。 */
function numberProjectGroups(rows: Record<string, any>[]): Record<string, any>[] {
  let number = 0
  return rows.map((row) => {
    if (row.projectSpan) number++
    return { ...row, projectNo: number || undefined }
  })
}
/** 只合并连续项目；每组一个序号、一个项目格。 */
export function groupProjectMaterials(rows: Record<string, any>[]): Record<string, any>[] {
  const groups = nestProjectMaterials(rows as ProjectMaterial[])
  return numberProjectGroups(
    groups.flatMap((group) =>
      group.materials.map((row, index) => ({
        ...row,
        processId: group.processId,
        processName: group.projectName,
        icon: group.projectIcon,
        projectGroupKey: group.groupKey,
        projectSpan: index === 0 ? group.materials.length : 0,
      }))
    )
  )
}
/** 先按原行取刀模，再展开制造投入，保证一行变多行后刀模仍与来源对应。 */
function bomMaterialPrintRows(data: DocsetData, template: 'A' | 'B' = 'A'): Record<string, any>[] {
  const original = flatten(data.bom.items || [])
  const positions = dieLocationRows(data.workSpec.dieLocation, data.bom.items, data.workSpec.dieLocationText)
  return materialModeRows(original.map((row, index) => ({ ...row, dieLocation: positions[index] || row.dieLocation || '' })), data, template)
}
export function projectMaterialPrintRows(data: DocsetData, template: 'A' | 'B' = 'A'): Record<string, any>[] {
  const bom = bomMaterialPrintRows(data, template)
  if (data.workSpec.projectMaterials === undefined)
    return data.published ? groupProjectMaterials(bom) : groupBomMaterials(bom)
  const positions = data.workSpec.dieLocation || {}
  const legacy = data.workSpec.dieLocationText?.split(/\r?\n/) || []
  return numberProjectGroups(
    data.workSpec.projectMaterials.flatMap((group) => {
      const rows = materialModeRows(group.materials, data, template)
      return rows.map((row, index) => ({
        ...row,
        // 项目材料快照里的 dieLocation 可能为空；刀模位置 map 才是按材料行维护的最新值。
        dieLocation: positions[dieLocationKey(row)] || row.dieLocation || legacy[index] || '',
        processId: group.processId,
        processName: group.projectName,
        icon: group.projectIcon || bom.find((item) => item.processId === group.processId)?.icon,
        projectGroupKey: group.groupKey,
        projectSpan: index === 0 ? rows.length : 0,
      }))
    })
  )
}
/** 仅用于BOM回退；独立维护的项目材料及其快照沿用自己的组模型。 */
export function groupBomMaterials(rows: Record<string, any>[]): Record<string, any>[] {
  return numberProjectGroups(
    bomGroupRows(rows, true).map((group) => ({
      ...group.item,
      projectGroupKey: group.groupKey,
      projectSpan: group.span,
      bomGroupLabel: group.label,
    }))
  )
}

/** A版固定行数分页：组跨页时在每页重新起合并格，保留全局项目序号。 */
function materialPageRows(rows: Record<string, any>[], start: number, capacity: number): Record<string, any>[] {
  const page: Record<string, any>[] = rows.slice(start, start + capacity).map(row => ({ ...row, projectSpan: 0 }))
  for (let i = 0; i < page.length;) {
    let end = i + 1
    while (end < page.length && page[end].projectGroupKey === page[i].projectGroupKey) end++
    page[i].projectSpan = end - i
    i = end
  }
  return page
}
/** 刀模位置按 BOM 行（展平后）对齐取值，与纸张行序一致。map 优先；该行无 map 值时回退旧版多行文本（dieLocationText，按行对齐）。 */
export function dieLocationRows(
  map: DieLocationMap | undefined,
  items: Record<string, any>[] | null | undefined,
  legacyText?: string
): string[] {
  const legacy = legacyText ? legacyText.split(/\r?\n/) : []
  return flattenedBom(items).map(
    (row, index) => (map && map[dieLocationKey(row)]) || (legacy[index] || '').trim()
  )
}

/**
 * 草稿打印按 dieRowRefs 的 dieId 回查刀模台账当前库位，回填 dieLocation（dev-20261211-040）。
 * 只对草稿调用；已发布版本仍用冻结快照。查不到/接口失败保留原快照并给 warning。
 */
export async function enrichDieLocationsFromLedger(
  workSpec: ProductWorkSpec,
  warnings: string[] = []
): Promise<void> {
  const refs = Object.entries(workSpec.dieRowRefs || {})
  if (!refs.length) return
  const uniqueDies = new Map<number, string>()
  for (const [, ref] of refs) {
    const dieId = Number(ref?.dieId)
    const dieNo = String(ref?.dieNo || '').trim()
    if (Number.isFinite(dieId) && dieId > 0 && dieNo) uniqueDies.set(dieId, dieNo)
  }
  if (!uniqueDies.size) return
  const locations = new Map<number, string>()
  await Promise.all(
    [...uniqueDies].map(async ([dieId, dieNo]) => {
      try {
        const response: any = await engineeringResourceApi.dies({
          keyword: dieNo,
          pageNum: 1,
          pageSize: 10,
        })
        const records: any[] = Array.isArray(response?.data?.records) ? response.data.records : []
        const found = records.find((row) => Number(row.dieId ?? row.die_id) === dieId)
        if (found) locations.set(dieId, String(found.location ?? ''))
      } catch {
        warnings.push(`刀模 ${dieNo} 位置读取失败，打印沿用规范快照`)
      }
    })
  )
  if (!locations.size) return
  const map: Record<string, string> = { ...(workSpec.dieLocation || {}) }
  for (const [key, ref] of refs) {
    const location = locations.get(Number(ref?.dieId))
    if (location === undefined) continue
    map[key] = location
    ref.location = location
  }
  workSpec.dieLocation = map
}
function specText(data: DocsetData) {
  return {
    engineeringNotes: data.workSpec.engineeringRequirements,
    diePositionRows: dieLocationRows(
      data.workSpec.dieLocation,
      data.bom.items || [],
      data.workSpec.dieLocationText
    ),
    changeLines: [...data.workSpec.changes]
      .filter((change) => change.print && change.text.trim())
      .sort((a, b) => (a.date || '').localeCompare(b.date || ''))
      .map((change) => ({
        text: (change.date ? change.date.slice(2) + '　' : '') + change.text,
        color: change.color,
      })),
  }
}
/** 附页已由DOM确认需要，再按附页正文宽度分行；不用于判断主表是否溢出。 */
export function detailTextLines(text: string, color?: string): PaperTextLine[] {
  return paperLines(text, 44).map((line) => ({ text: line, color }))
}

/** 去掉富文本标签；实现与打印共用 @/utils/materialSpec.plainText。 */
export const plain = plainText
/** B模板规格独立成列，保留尺寸与跳距，不拼接模数或基数。 */
export function workSpecMaterialDimensions(row?: Record<string, any> | null): string {
  if (!row) return ''
  const width = Number(row.widthMm),
    length = Number(row.lengthMm)
  const specification =
    Number.isFinite(width) && width > 0 && Number.isFinite(length) && length > 0
      ? width + '*' + length + 'mm'
      : plain(row.specification)
  const split = plain(row.split)
  return specification + (split ? '跳' + split : '')
}
/**
 * 作业规范「规格及模数」：只组合 BOM 事实，尺寸 0 视为未填。
 * 判定顺序与 BOM 打印、定版固化同源 → `@/utils/materialSpec`（dev-20261026-009）。
 */
export const workSpecMaterialSpec = composeMaterialSpec
/** 空 icon = 文字符号工序：预览/打印用作业说明文本当符号（dev-20261026-006）。 */
export function workSpecSymbolText(item: Record<string, any>): string {
  return plain(item.icon) ? '' : plain(item.workInstruction)
}

export function workSpecStepSubscript(item: Record<string, any>): string {
  return [item.indexNumber == null ? '' : String(item.indexNumber), plain(item.workInstruction)]
    .filter(Boolean)
    .join(' ')
}
export function workSpecOperationRemark(row?: Record<string, any>): string {
  if (!row) return ''
  return [
    plain(row.remark),
    ...(row.children || []).map((item: Record<string, any>) => plain(item.remark)),
  ]
    .filter(Boolean)
    .join('；')
}
export function printParams(row: Record<string, any>): Record<string, any> {
  try {
    return JSON.parse(row.customProcessParams || '{}') || {}
  } catch {
    return {}
  }
}
function flatten(items: Record<string, any>[]): Record<string, any>[] {
  return items.flatMap((row) => [row, ...flatten(row.children || [])])
}
export const flowGroups = ProcessCategoryEnum.items
  .filter((item) => item.value !== 'OTHER')
  .map((item, index) => ({
    value: item.value,
    label: item.label,
    symbol: ['□', '△', '▽'][index] || '',
  }))
export const printCapacities = [12, 5, 7, 4]

export async function loadDocset(productId: number): Promise<DocsetData> {
  const specification = await productWorkSpecApi.get(productId)
  const full = specification.data?.sourceData
  if (!full?.product) throw new Error('未找到产品资料')
  const data: DocsetData = {
    product: full.product,
    bom: full.bom || {},
    materialSchemes: full.materialSchemes,
    routing: full.routing || {},
    workSpec: normalizeWorkSpec(specification.data || {}),
    files: [],
    warnings: [],
  }
  try {
    const dictionary: any = await attachmentRefApi.documentTypes()
    const rules: Record<string, PrintRule> = {}
    for (const type of dictionary.data || []) {
      if (!type.code || !type.printModule) continue
      rules[type.code] = {
        module: type.printModule,
        position: Number(type.printPosition ?? 999),
      }
    }
    data.printRules = rules
  } catch {
    data.warnings.push('打印顺序规则不可用，按录入顺序出纸')
  }
  const jobs = [
    {
      label: '材料项目图标',
      run: async () => {
        const ids = [
          ...new Set(
            [...flatten(data.bom.items || []), ...(data.workSpec.projectMaterials || [])]
              .map((row) => Number(row.processId))
              .filter(Boolean)
          ),
        ]
        const results = await Promise.allSettled(ids.map((id) => standardProcessApi.getById(id)))
        const icons = new Map<number, string>()
        results.forEach((result, i) => {
          if (result.status === 'fulfilled') {
            const item: any = result.value.data
            if (item?.icon) icons.set(ids[i], item.icon)
          } else data.warnings.push('项目图标加载失败，保留项目名称')
        })
        const enrich = (rows: any[]): any[] =>
          rows.map((row) => ({
            ...row,
            icon: icons.get(Number(row.processId)) || row.icon,
            ...(row.children ? { children: enrich(row.children) } : {}),
          }))
        data.bom = { ...data.bom, items: enrich(data.bom.items || []) }
        if (data.workSpec.projectMaterials)
          data.workSpec.projectMaterials = data.workSpec.projectMaterials.map((group) => ({
            ...group,
            projectIcon: icons.get(Number(group.processId)) || group.projectIcon,
          }))
      },
    },
    {
      label: '客供资料',
      run: async () => {
        const r: any = await attachmentApi.customerDocs(productId)
        appendFiles(data, r.data || [], true, new Set(data.workSpec.customerPrintAttachmentIds || []))
      },
    },
    {
      label: '产品文件',
      run: async () => {
        // 产品文件改按产品查引用（refsByProduct）：补显经公共组件新上传的图纸/文件（dev-20261014-036）
        const r: any = await attachmentRefApi.refsByProduct(productId)
        const draftFiles = specification.data?.draftFiles || []
        const managed = data.workSpec.draftManaged === true
        const selected = new Map(
          (data.workSpec.draftAttachments || []).map((file) => [file.attachmentId, file])
        )
        let otherRefs: any[] = []
        if (managed) {
          try {
            const dictionary = await attachmentRefApi.documentTypes()
            if (!Array.isArray(dictionary.data) || !dictionary.data.length)
              throw new Error('未读取到资料类型字典')
            const knownTypes = new Set(
              dictionary.data
                .filter((type: any) => !!type.parentCode)
                .map((type: any) => type.code)
            )
            // 只补入字典证实属于其它资料域的引用；工程类型按祖先链判定（三级树），停用/新增工程类型不得补回。
            otherRefs = (r.data || []).filter((file: any) => {
              if (!knownTypes.has(file.documentType)) return false
              return !typeBelongsToCategory(
                dictionary.data,
                file.documentType,
                'ENGINEERING_DOC'
              )
            })
          } catch (cause) {
            data.warnings.push(
              '工程资料字典不可用，仅展示已保存草稿附件：' +
                (cause instanceof Error ? cause.message : String(cause))
            )
          }
        }
        const source = managed ? [...draftFiles, ...otherRefs] : r.data || []
        const rows = source.map((x: any) => ({
          id: x.attachmentId ?? x.id,
          fileName: x.fileName,
          displayName: x.displayName,
          category: x.category || engineeringDocumentTypeLabel(x.documentType),
          documentType: x.documentType,
          fileType: x.fileType,
          drawingNo: x.drawingNo,
          version: x.version,
          fileRole: x.fileRole,
          isCurrent: x.isCurrent,
          released: x.released,
          section:
            managed && selected.has(x.attachmentId)
              ? x.documentType === 'PRINT_GUIDE'
                ? 'print'
                : 'atlas'
              : undefined,
          draftManaged: managed && selected.has(x.attachmentId),
          printSelected:
            managed && selected.has(x.attachmentId)
              ? selected.get(x.attachmentId)?.print !== false
              : undefined,
        }))
        appendFiles(data, rows, false)
      },
    },
    {
      label: '刀模位置',
      run: async () => {
        // 草稿打印按行级刀模关联查询台账当前库位；已发布版本走 loadDocsetForVersion，不经过这里。
        await enrichDieLocationsFromLedger(data.workSpec, data.warnings)
      },
    },
  ]
  const results = await Promise.allSettled(jobs.map((job) => job.run()))
  results.forEach((result, i) => {
    if (result.status === 'rejected')
      data.warnings.push(
        `${jobs[i].label}加载失败：${result.reason instanceof Error ? result.reason.message : '请重试'}`
      )
  })
  if (!data.workSpec.draftManaged) data.files.sort((a, b) => a.id - b.id)
  return data
}
function appendFiles(data: DocsetData, rows: any[], customer: boolean, customerPrintIds?: Set<number>) {
  for (const row of rows) {
    const id = Number(row.id)
    if (!id || data.files.some((file) => file.id === id)) continue
    const originalName = row.fileName || row.file_name || '未命名文件'
    const name = row.displayName || row.display_name || originalName
    const category = row.category || (customer ? '客供资料' : '')
    const documentType = row.documentType || row.document_type || ''
    const mime = row.fileType || row.file_type || ''
    const kind = detectFileKind(name, mime)
    const section = customer
      ? 'customer'
      : row.section || sectionForDocumentType(documentType, category)
    data.files.push({
      key: String(id),
      id,
      name,
      originalName,
      category,
      documentType: documentType || undefined,
      kind,
      section,
      productFile: !customer,
      drawingNo: row.drawingNo,
      version: row.version,
      fileRole: row.fileRole,
      isCurrent: row.isCurrent,
      released: row.released,
      printSelected: customer ? !!customerPrintIds?.has(id) : row.printSelected,
      draftManaged: row.draftManaged,
    })
  }
}

/**
 * 按【已发布版本】组装文档集（dev-20261011-036；统一读取 dev-20261013-011）：只读该版快照，不读当前态。
 * - 新发布版本（含 DOCSET_JSON 完整快照）：**只读该快照**，不请求当前产品/BOM/路线/图标/附件清单补空；
 * - 旧发布版本（无 DOCSET_JSON）：退回 SPEC_JSON/BOM/ROUTING/DRAWING 引用（仍按引用 id 取已批准版本，不回退工作态），
 *   并显式标注「未固化完整快照，可能缺项」。
 */
export async function loadDocsetForVersion(
  productId: number,
  versionId: number,
  productCode = '',
  productName = ''
): Promise<DocsetData> {
  const res: any = await productWorkSpecApi.getVersion(versionId)
  const version = res?.data?.version
  const items: Record<string, any>[] = res?.data?.items || []
  if (!version) throw new Error('发布版本不存在')
  const docsetItem = items.find((item) => item.resourceType === 'DOCSET_JSON')
  const data = docsetItem
    ? buildDocsetFromSnapshot(productId, docsetItem.snapshotJson, productCode, productName)
    : await buildDocsetFromLegacyRefs(productId, items, productCode, productName)
  // 草稿版本仍可编辑：刀模位置按行级关联回查台账当前库位；发布版本保持冻结快照。
  if (String(version.status || '').toUpperCase() === 'DRAFT')
    await enrichDieLocationsFromLedger(data.workSpec, data.warnings)
  return data
}

/**
 * 由 DOCSET_JSON 完整快照组装文档集（dev-20261013-011）。快照自包含，全程不触网。
 * 快照损坏 / 无法解析时抛错（不输出看似完整的文档）。
 */
export function buildDocsetFromSnapshot(
  productId: number,
  snapshotJson: string | null | undefined,
  productCode = '',
  productName = ''
): DocsetData {
  const snapshot = parseDocsetSnapshot(snapshotJson)
  const data: DocsetData = {
    published: true,
    product: {
      productId,
      productCode: snapshot.productCode || productCode || '',
      productName: snapshot.productName || productName || '',
      customerName: snapshot.customerName || '',
    },
    bom: snapshot.bom || {},
    materialSchemes: snapshot.materialSchemes,
    routing: snapshot.routing || {},
    workSpec: normalizeWorkSpec(snapshot.spec || {}),
    files: [],
    warnings: [],
  }
  for (const file of snapshot.files || []) data.files.push(snapshotFileToDocFile(file))
  data.warnings.push(...snapshotWarnings(snapshot, data.files.length))
  if (!data.workSpec.draftManaged) data.files.sort((a, b) => a.id - b.id)
  return data
}

/** 旧发布版本（无完整快照）退回引用读取；显式标注未固化，不回退工作态。 */
export async function buildDocsetFromLegacyRefs(
  productId: number,
  items: Record<string, any>[],
  productCode = '',
  productName = ''
): Promise<DocsetData> {
  const data: DocsetData = {
    published: true,
    product: { productId, productCode: productCode || '', productName: productName || '' },
    bom: {},
    routing: {},
    workSpec: normalizeWorkSpec({}),
    files: [],
    warnings: [],
  }
  data.warnings.push('该版本未固化完整快照（旧版发布），工程图/客供等可能缺项')

  // 规范正文：SPEC_JSON 快照；缺失或解析失败显式提示，不用空对象冒充。
  const specItem = items.find((item) => item.resourceType === 'SPEC_JSON')
  if (!specItem) {
    data.warnings.push('该发布版本未包含规范正文快照')
  } else {
    const spec = parseSnapshotStrict(specItem.snapshotJson)
    if (!spec.ok) data.warnings.push('该版规范正文快照解析失败，正文可能缺项')
    data.workSpec = normalizeWorkSpec(spec.value as Partial<ProductWorkSpec>)
  }

  // BOM：引用已批准版本（按引用 id 读取，非当前态），读取失败显式提示。
  const bomItem = items.find((item) => item.resourceType === 'BOM')
  const bomRef = parseSnapshotStrict(bomItem?.snapshotJson)
  if (!bomItem) data.warnings.push('该发布版本未包含 BOM 引用')
  else if (bomRef.ok && bomRef.value.bomId) {
    try {
      const r: any = await productBomApi.getEngineeringBomInfo(Number(bomRef.value.bomId))
      data.bom = r?.data || {}
    } catch {
      data.warnings.push('该版 BOM 读取失败')
    }
  } else if (!bomRef.ok) data.warnings.push('该版 BOM 引用解析失败')

  // 工艺路线：同上。
  const routeItem = items.find((item) => item.resourceType === 'ROUTING')
  const routeRef = parseSnapshotStrict(routeItem?.snapshotJson)
  if (!routeItem) data.warnings.push('该发布版本未包含工艺路线引用')
  else if (routeRef.ok && routeRef.value.routingId) {
    try {
      const r: any = await productRouteApi.getProductRouteInfo(Number(routeRef.value.routingId))
      data.routing = r?.data || {}
    } catch {
      data.warnings.push('该版工艺路线读取失败')
    }
  } else if (!routeRef.ok) data.warnings.push('该版工艺路线引用解析失败')

  // 工程图：读取**全部** DRAWING 条目，按发布清单入集，不受当前现行/下发标记过滤。
  const drawing = buildVersionFiles(items)
  data.files.push(...drawing.files)
  data.warnings.push(...drawing.warnings)

  // 旧版未固化：不补取当前态冒充历史。
  data.unavailableSections = {
    customer: '该发布版本未收录客供资料。请切换工作态查看当前资料；完整归档需另行发布新版本。',
  }
  data.warnings.push(data.unavailableSections.customer!)
  data.warnings.push('材料项目图标未随该发布版本固化，预览不补取当前图标')

  data.files.sort((a, b) => a.id - b.id)
  return data
}

/** B的测量源：所有材料/备注在前，全部流程随后连续排列。 */
export function workSpecFlowSource(data: DocsetData): DocPage {
  const text = specText(data)
  const materials = projectMaterialPrintRows(data, 'B')
  const diePositions = materials.map((row) => row.dieLocation || '')
  return {
    key: 'spec-b-source',
    section: 'spec',
    title: '产品作业规范',
    kind: 'spec',
    continuation: 0,
    engineeringNotes: text.engineeringNotes,
    diePositionRows: diePositions,
    changeLines: text.changeLines,
    rows: materials,
    groups: flowGroups.map((group) => ({
      ...group,
      rows: (data.routing.items || []).filter((row: any) => row.processCategory === group.value),
    })),
  }
}
export function makePages(
  data: DocsetData,
  sections: string[],
  fileIds: string[],
  images: Record<string, FileImage[]>,
  overflow: Record<string, PaperTextLine[]> = {},
  specTemplate: 'A' | 'B' = 'A',
  measuredSpecPages: string[] = [],
  generateOverflowAppendix = false
): DocPage[] {
  const pages: DocPage[] = []
  const printFiles = orderedPrintFiles(data.files, fileIds, data.printRules)
  const all = flatten(data.routing.items || [])
  const printRows = all.filter((row) => row.majorCategory === 'PRINT')
  const assembly = data.routing.items || []
  for (const section of documentSections.filter((item) => sections.includes(item.key))) {
    if (section.key === 'spec') {
      if (specTemplate === 'B') {
        pages.push(
          ...(measuredSpecPages.length
            ? measuredSpecPages.map(
                (flowHtml, index): DocPage => ({
                  key: `spec-b-${index}`,
                  section: 'spec',
                  title: '产品作业规范',
                  kind: 'spec',
                  flowHtml,
                })
              )
            : [
                {
                  key: 'spec-b-pending',
                  section: 'spec',
                  title: '产品作业规范',
                  kind: 'spec',
                  flowPending: true,
                } as DocPage,
              ])
        )
      }
      const materialCapacity = 14
      const bom = groupBomMaterials(bomMaterialPrintRows(data))
      const diePositions = bom.map(row => row.dieLocation || '')
      const groups = flowGroups.map((group) => ({
        ...group,
        rows: assembly.filter((row: any) => row.processCategory === group.value),
      }))
      const capacities = [14, 6, 14]
      const text = specText(data)
      const count = Math.max(
        1,
        Math.ceil(bom.length / materialCapacity),
        Math.ceil(diePositions.length / materialCapacity),
        ...groups.map((group, i) => Math.ceil(group.rows.length / capacities[i]))
      )
      for (let i = 0; specTemplate === 'A' && i < count; i++)
        pages.push({
          key: `spec-${i}`,
          section: 'spec',
          title: '产品作业规范',
          kind: 'spec',
          continuation: i,
          engineeringNotes: text.engineeringNotes,
          diePositionRows: diePositions.slice(
            i * materialCapacity,
            (i + 1) * materialCapacity
          ),
          changeLines: text.changeLines,
          rows: materialPageRows(bom, i * materialCapacity, materialCapacity),
          groups: groups.map((group, j) => ({
            label: group.label,
            symbol: group.symbol,
            rows: group.rows.slice(i * capacities[j], (i + 1) * capacities[j]),
          })),
        })
      const details = pages
        .filter((page) => page.kind === 'spec')
        .flatMap((page) => overflow[page.key] || [])
      // B 版取消工程内容附页：超页由测量分页承接（dev-20261031-007），附页只服务 A 版。
      for (let i = 0; generateOverflowAppendix && specTemplate === 'A' && i < details.length; i += 48)
        pages.push({
          key: 'spec-details-' + i,
          section: 'spec',
          title: '产品作业规范 · 工程内容附页',
          kind: 'spec-details',
          detailLines: details.slice(i, i + 48),
        })
      const uncategorized = assembly.filter(
        (row: any) => !flowGroups.some((group) => group.value === row.processCategory)
      )
      for (let i = 0; i < uncategorized.length; i += 22)
        pages.push({
          key: `flow-${i}`,
          section: 'spec',
          title: '产品作业规范 · 未分类工序',
          kind: 'flow',
          rows: uncategorized.slice(i, i + 22),
        })
      // 旧快照/资料映射明确属于spec的附件也必须实际出纸，不能只留在files数组。
      for (const file of printFiles.filter((file) => file.section === 'spec'))
        (images[file.key] || []).forEach((image, i) =>
          pages.push({
            key: `file-${file.key}-${i}`,
            section: 'spec',
            title: `产品作业规范 · ${documentFileCaption(file)}`,
            kind: 'image',
            file,
            image,
          })
        )
    } else if (section.key === 'print') {
      const groups = [...flowGroups, { value: '', label: '未分类', symbol: '' }].map(
        (group, j) => ({
          ...group,
          capacity: printCapacities[j]!,
          remark: data.workSpec.printRemarks[group.value] || '',
          rows: printRows.filter((row) =>
            group.value
              ? row.processCategory === group.value
              : !flowGroups.some((g) => g.value === row.processCategory)
          ),
        })
      )
      const count = Math.max(
        1,
        ...groups.map((group, j) => Math.ceil(group.rows.length / printCapacities[j]))
      )
      const showFilm = printRows.some((row) => String(printParams(row).filmNo ?? '').length > 0)
      // 每组图区（dev-20261211-018）：第 1 张主图（仅首页），其后按本页印序行出各自色版图。
      const printFileList = printFiles.filter((file) => file.section === 'print')
      const mainImageOf = (type: string) => {
        const file = printFileList.find((item) => item.documentType === type)
        return file ? images[file.key]?.[0] : undefined
      }
      const mainImages: Record<string, FileImage | undefined> = {
        PANEL: mainImageOf('ENG_PNL_PM'),
        UP_LINE: mainImageOf('ENG_UPR_PM'),
        DOWN_LINE: mainImageOf('ENG_LWR_PM'),
      }
      // 图注序号与表内印序一致：continuation * capacity + 行下标 + 1。
      const rowImages = (row: Record<string, any>, sequence: number) => {
        const name = printingRowName(row)
        return printingStyleImageIds(row).map((fileId) => ({
          url: attachmentApi.downloadUrl(fileId),
          caption: `${sequence}.${name ? ` ${name}` : ''}`,
        }))
      }
      for (let i = 0; i < count; i++)
        pages.push({
          key: `print-${i}`,
          section: 'print',
          title: '印刷规范',
          kind: 'print',
          continuation: i,
          showFilm,
          groups: groups
            .filter((group) => group.rows.length > 0)
            .map((group) => {
              const capacity = group.capacity || 1
              const rows = group.rows.slice(i * capacity, (i + 1) * capacity)
              const mainImage = i === 0 ? mainImages[group.value || ''] : undefined
              return {
                ...group,
                rows,
                // 主图只随本组首页出；续页只出本页行对应的色版图，不重复主图。
                plates: [
                  ...(mainImage ? [{ url: mainImage.url, caption: '印刷主图' }] : []),
                  ...rows.flatMap((row, index) => rowImages(row, i * capacity + index + 1)),
                ],
              }
            }),
        })
      const details = pages
        .filter((page) => page.kind === 'print')
        .flatMap((page) => overflow[page.key] || [])
      for (let i = 0; i < details.length; i += 48)
        pages.push({
          key: 'print-details-' + i,
          section: 'print',
          title: '印刷规范 · 内容附页',
          kind: 'spec-details',
          detailLines: details.slice(i, i + 48),
        })
      // 指导图跟随印刷表，整套文档中不再在工程图集重复打印；仅允许现行已下发的预览件。
      const files = printFiles.filter((file) => file.section === 'print')
      for (const file of files)
        (images[file.key] || []).forEach((image, i) =>
          pages.push({
            key: `file-${file.key}-${i}`,
            section: 'print',
            title: '印刷指导图',
            kind: 'image',
            file,
            image,
          })
        )
    } else if (section.key === 'ink') {
      const groups = inkRecordPages(data.inkRecords ?? data.workSpec.inkBatches ?? [])
      groups.forEach((inkRecords, i) => pages.push({ key: `ink:${i}`, section: 'ink', title: '油墨调配记录表', kind: 'ink', inkRecords }))
    } else if (section.key === 'color') {
      // 分色检查表：电子表纸张固定一张（未填写也可预览空白），历史附件排其后。
      pages.push({ key: 'color', section: 'color', title: '规范分色检查表', kind: 'color' })
      const files = printFiles.filter((file) => file.section === 'color')
      for (const file of files)
        (images[file.key] || []).forEach((image, i) =>
          pages.push({
            key: `file-${file.key}-${i}`,
            section: 'color',
            title: `规范分色检查表 · ${documentFileCaption(file)}`,
            kind: 'image',
            file,
            image,
          })
        )
    } else {
      const sectionFiles = printFiles.filter((file) => file.section === section.key)
      // 结构图只在「产品作业规范」第 1 位出纸（dev-20261211-027）；工程图集预览与打印不再重复出图。
      const files =
        section.key === 'atlas'
          ? sectionFiles.filter((file) => !isStructureDrawingFile(file))
          : sectionFiles
      for (const file of files)
        (images[file.key] || []).forEach((image, i) =>
          pages.push({
            key: `file-${file.key}-${i}`,
            section: section.key,
            title: `${section.label} · ${productFileCategoryLabel(file.category)}`,
            kind: 'image',
            file,
            image,
          })
        )
      // 图集只剩结构图时，结构图已随规范出纸，不再补空白图集页；真正无文件的图集仍保留空页。
      if (!files.length && (section.key !== 'atlas' || !sectionFiles.length))
        pages.push({
          key: `${section.key}-empty`,
          section: section.key,
          title: section.label,
          kind: 'empty',
          emptyMessage: data.unavailableSections?.[section.key],
        })
    }
  }
  return pages
}

/** 使用实际DOM布局顺序装入A4；返回的HTML仅来自已安全渲染的Vue只读纸张。 */
export function paginateMeasuredWorkSpec(source: HTMLElement): string[] {
  const doc = source.ownerDocument
  const host = doc.createElement('div')
  host.style.cssText = `position:absolute;left:-100000px;top:0;width:${source.offsetWidth}px;visibility:hidden;pointer-events:none`
  doc.body.append(host)
  const pages: HTMLElement[] = []
  let page: HTMLElement
  let footer: HTMLElement
  const sourceHeader = source.querySelector(':scope > header')!
  const sourceFooter = source.querySelector(':scope > footer')!
  const clone = <T extends Node>(node: T) => node.cloneNode(true) as T
  function nextPage() {
    if (pages.length >= 1000) throw new Error('作业规范页数过多，请检查内容或字号')
    page = source.cloneNode(false) as HTMLElement
    page.classList.remove('continuous')
    page.classList.add('flow-page')
    const heading = clone(sourceHeader)
    if (pages.length && !heading.querySelector('span')) {
      const continuation = doc.createElement('span')
      continuation.textContent = '（续）'
      heading.append(continuation)
    }
    footer = clone(sourceFooter) as HTMLElement
    const number = footer.lastElementChild as HTMLElement
    number.textContent = ''
    number.setAttribute('data-work-spec-page', '')
    page.append(heading, footer)
    host.append(page)
    pages.push(page)
  }
  const fits = () => {
    // 结构图首次出现的页保留结构图标题，后续纯流程页才使用上线列标题。
    for (const table of page.querySelectorAll<HTMLTableElement>('table.flows')) {
      const original = source.querySelector<HTMLTableElement>('table.flows')!
      const merged = table.tHead?.querySelector('th.structure-title')
      if (table.querySelector('.structure-art')) {
        if (!merged && original.tHead) table.tHead?.replaceWith(clone(original.tHead))
      } else if (merged) {
        const upperHeading = original.tBodies[0]?.rows[7]?.querySelectorAll('th')
        if (upperHeading?.length === 3)
          merged.replaceWith(...Array.from(upperHeading, (cell) => clone(cell)))
      }
    }
    return page.scrollHeight <= page.clientHeight + 1
  }
  const hasContent = () => page.children.length > 2
  const insert = (node: HTMLElement) => page.insertBefore(node, footer)

  function tableFragment(table: HTMLTableElement) {
    const fragment = table.cloneNode(false) as HTMLTableElement
    for (const child of table.children)
      if (child.tagName === 'COLGROUP' || child.tagName === 'THEAD') fragment.append(clone(child))
    const body = doc.createElement('tbody')
    fragment.append(body)
    insert(fragment)
    return { fragment, body }
  }

  function rowGroups(rows: HTMLTableRowElement[]) {
    const groups: HTMLTableRowElement[][] = []
    for (let start = 0; start < rows.length; ) {
      let end = start
      for (let i = start; i <= end; i++) {
        for (const cell of rows[i].cells)
          end = Math.min(rows.length - 1, Math.max(end, i + cell.rowSpan - 1))
        if (Array.from(rows[i].cells).every((cell) => cell.tagName === 'TH'))
          end = Math.min(rows.length - 1, Math.max(end, i + 1))
      }
      groups.push(rows.slice(start, end + 1))
      start = end + 1
    }
    return groups
  }

  // 超高的带跨行结构图组退化为逐行单元格，保留结构图和列对齐，不裁切正文。
  function expandSpans(rows: HTMLTableRowElement[]) {
    const active: { column: number; until: number; cell: HTMLTableCellElement }[] = []
    return rows.map((row, rowIndex) => {
      const result = clone(row)
      const original = Array.from(result.cells)
      result.replaceChildren()
      let column = 0,
        index = 0
      while (
        index < original.length ||
        active.some((span) => span.until >= rowIndex && span.column >= column)
      ) {
        const span = active.find((item) => item.column === column && item.until >= rowIndex)
        if (span) {
          const empty = span.cell.cloneNode(false) as HTMLTableCellElement
          empty.removeAttribute('rowspan')
          result.append(empty)
          column += empty.colSpan
        } else {
          const cell = original[index++]
          if (!cell) break
          if (cell.rowSpan > 1)
            active.push({ column, until: rowIndex + cell.rowSpan - 1, cell: clone(cell) })
          cell.removeAttribute('rowspan')
          result.append(cell)
          column += cell.colSpan
        }
      }
      return result
    })
  }

  function addMaterials(table: HTMLTableElement) {
    const rows = Array.from(table.tBodies[0]?.rows || []).map((row) => clone(row))
    let numberCell: HTMLTableCellElement | undefined
    let projectCell: HTMLTableCellElement | undefined
    let remaining = 0
    // B 版序号与项目都按项目组跨行合并，分页前先展开成每行一份，跨页后再按组重建。
    for (const row of rows) {
      if (remaining > 0 && projectCell) {
        if (numberCell) row.insertBefore(clone(numberCell), row.cells[0])
        row.insertBefore(clone(projectCell), row.cells[1])
        remaining--
      } else {
        numberCell = row.cells[0] ? clone(row.cells[0]) : undefined
        projectCell = row.cells[1] ? clone(row.cells[1]) : undefined
        remaining = (projectCell?.rowSpan || 1) - 1
      }
      if (numberCell) numberCell.rowSpan = 1
      if (projectCell) projectCell.rowSpan = 1
      if (row.cells[0]) row.cells[0].rowSpan = 1
      if (row.cells[1]) row.cells[1].rowSpan = 1
    }
    // B 版材料表为纯表格（七列，凹凸与备注已移到独立横条），分页只按行高切分（dev-20261031-007）。
    let current = tableFragment(table)
    for (const row of rows) {
      const copy = clone(row)
      current.body.append(copy)
      if (fits()) continue
      copy.remove()
      if (!current.body.rows.length) {
        current.fragment.remove()
        if (!hasContent()) throw new Error('材料单行超过A4可用高度，请检查字号')
      }
      nextPage()
      current = tableFragment(table)
      current.body.append(copy)
      if (!fits()) throw new Error('材料单行超过A4可用高度，请检查字号')
    }
    // 跨页时重建序号与项目两列的合并，同组延续到下一页仍是同一个序号；
    // 右侧凹凸/加工要求仍按原列定位。
    for (const printedPage of pages)
      for (const materialTable of printedPage.querySelectorAll<HTMLTableElement>(
        'table.materials'
      )) {
        let group: string | undefined
        let numberFirst: HTMLTableCellElement | undefined
        let projectFirst: HTMLTableCellElement | undefined
        for (const row of Array.from(materialTable.tBodies[0]?.rows || [])) {
          const next = row.dataset.materialGroup
          if (next && next === group && projectFirst) {
            projectFirst.rowSpan++
            row.cells[1].remove()
            if (numberFirst) {
              numberFirst.rowSpan++
              row.cells[0].remove()
            }
          } else {
            numberFirst = row.cells[0]
            projectFirst = row.cells[1]
            group = next
          }
        }
      }
  }

  function addTable(table: HTMLTableElement) {
    if (table.classList.contains('materials')) {
      addMaterials(table)
      return
    }
    let current = tableFragment(table)
    function advance() {
      if (!current.body.children.length) current.fragment.remove()
      nextPage()
      current = tableFragment(table)
    }
    function splitRow(row: HTMLTableRowElement) {
      const selector =
        '.material-remarks-content,.material-name,.cell-single,.operation-remark,.symbol sub,.die-position'
      let remaining = Array.from(row.querySelectorAll<HTMLElement>(selector), (node) =>
        Array.from(node.textContent || '')
      )
      if (!remaining.some((text) => text.length))
        throw new Error('单行内容超过A4可用高度，请减小该列字号')
      let first = true
      while (remaining.some((text) => text.length)) {
        const copy = clone(row)
        if (!first) copy.querySelectorAll('.structure').forEach((cell) => cell.replaceChildren())
        const targets = Array.from(copy.querySelectorAll<HTMLElement>(selector))
        current.body.append(copy)
        const maximum = Math.max(...remaining.map((text) => text.length))
        const prefixLength = (text: string[], amount: number) =>
          Math.ceil((text.length * amount) / maximum)
        function setPrefix(amount: number) {
          targets.forEach((target, i) => {
            target.textContent = remaining[i].slice(0, prefixLength(remaining[i], amount)).join('')
          })
        }
        let low = 0,
          high = maximum
        while (low < high) {
          const mid = Math.ceil((low + high) / 2)
          setPrefix(mid)
          if (fits()) low = mid
          else high = mid - 1
        }
        if (!low) {
          copy.remove()
          const occupied = current.body.children.length > 0 || page.children.length > 3
          if (!occupied) throw new Error('该内容最小片段无法放入A4，请减小字号')
          advance()
          continue
        }
        setPrefix(low)
        first = false
        remaining = remaining.map((text) => text.slice(prefixLength(text, low)))
        if (remaining.some((text) => text.length)) advance()
      }
    }
    function addRows(rows: HTMLTableRowElement[]) {
      const copies = rows.map((row) => clone(row))
      current.body.append(...copies)
      if (fits()) return
      copies.forEach((row) => row.remove())
      if (
        rows.length === 1 &&
        rows[0].classList.contains('material-remarks') &&
        rows[0].querySelector('.material-remarks-content')?.textContent
      ) {
        splitRow(rows[0])
        return
      }
      if (current.body.children.length || page.children.length > 3) {
        advance()
        current.body.append(...copies)
        if (fits()) return
        copies.forEach((row) => row.remove())
      }
      if (rows.length > 1) {
        expandSpans(rows).forEach((row) => addRows([row]))
        return
      }
      splitRow(rows[0])
    }
    rowGroups(Array.from(table.tBodies[0]?.rows || [])).forEach(addRows)
    if (table.tFoot) addRows(Array.from(table.tFoot.rows))
    if (!current.body.children.length) current.fragment.remove()
  }

  function splitTextBlock(block: HTMLElement, selector: string) {
    const sourceText = block.querySelector<HTMLElement>(selector)!
    const records = sourceText.children.length
      ? (Array.from(sourceText.children) as HTMLElement[])
      : [sourceText]
    let remaining = records.map((node) => ({ node, text: Array.from(node.textContent || '') }))
    while (remaining.some((record) => record.text.length)) {
      const copy = clone(block),
        target = copy.querySelector<HTMLElement>(selector)!
      insert(copy)
      function setPrefix(amount: number) {
        target.replaceChildren()
        for (const record of remaining) {
          if (!record.text.length) continue
          if (!amount) break
          const part = record.node.cloneNode(false) as HTMLElement
          const count = Math.min(amount, record.text.length)
          part.textContent = record.text.slice(0, count).join('')
          target.append(part)
          amount -= count
        }
      }
      let low = 0,
        high = remaining.reduce((sum, record) => sum + record.text.length, 0)
      while (low < high) {
        const mid = Math.ceil((low + high) / 2)
        setPrefix(mid)
        if (fits()) low = mid
        else high = mid - 1
      }
      if (!low) {
        copy.remove()
        if (!hasContent()) throw new Error('变更内容最小片段无法放入A4，请减小字号')
        nextPage()
        continue
      }
      setPrefix(low)
      let consumed = low
      remaining = remaining.map((record) => {
        const count = Math.min(consumed, record.text.length)
        consumed -= count
        return { ...record, text: record.text.slice(count) }
      })
      if (remaining.some((record) => record.text.length)) nextPage()
    }
  }
  try {
    nextPage()
    for (const child of Array.from(source.children) as HTMLElement[]) {
      if (child === sourceHeader || child === sourceFooter) continue
      // 凹凸/备注横条虽然也是 <table>（为了与材料表列宽对齐），但按整块内容处理，不参与行切分。
      const stripBlock = child.classList.contains('emboss-strip') || child.classList.contains('notes-strip')
      if (child.tagName === 'TABLE' && !stripBlock) {
        addTable(child as HTMLTableElement)
        continue
      }
      const copy = clone(child)
      insert(copy)
      if (fits()) continue
      copy.remove()
      if (hasContent()) nextPage()
      insert(copy)
      if (fits()) continue
      copy.remove()
      if (child.querySelector('.changes-content')) splitTextBlock(child, '.changes-content')
      else if (child.querySelector('.notes-strip-content')) splitTextBlock(child, '.notes-strip-content')
      else throw new Error('内容块无法放入A4，请减小字号')
    }
    return pages.map((item) => item.outerHTML)
  } finally {
    host.remove()
  }
}
