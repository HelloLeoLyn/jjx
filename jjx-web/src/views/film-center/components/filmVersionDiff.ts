import { printRequirementsText } from '@/utils/printRequirements'
/**
 * 产品菲林版本内容对比（任务码 dev-20261208-147）。
 *
 * 两版 content 都由前端可取（GET film-master/versions/{versionId}），
 * 按 styleId 比对：新增 / 变更（只列差异字段）/ 移除，不新增后端聚合、不改表结构。
 */

export interface FilmVersionStyle {
  styleId: number
  styleNo?: string | null
  name?: string | null
  colorNo?: string | null
  printSide?: string | null
  printOptions?: string | null
  finish?: string | null
  mesh?: number | null
  imageFileId?: number | null
}

/** 版本内容弹窗的头部数据：字段来自详情接口的 version 块，发布信息可回退版本列表行。 */
export interface FilmVersionDetailData {
  versionId: number
  versionNo: number
  status: string
  publishedBy?: string | null
  publishedTime?: string | null
  designFileId?: number | null
  styles: FilmVersionStyle[]
}

/** 上一版本的最小数据集：版本号 + 快照行。 */
export interface FilmVersionPrevious {
  versionNo: number
  styles: FilmVersionStyle[]
}

export type DiffField = 'colorNo' | 'name' | 'printSide' | 'printOptions' | 'finish' | 'mesh' | 'imageFileId'

export interface StyleFieldChange {
  field: DiffField
  label: string
  /** 旧 → 新的展示文本；图片字段同时给出附件ID，供缩略图使用。 */
  before: string
  after: string
  beforeImageFileId: number | null
  afterImageFileId: number | null
}

export interface ChangedStyleRow {
  styleId: number
  styleNo: string
  name: string
  changes: StyleFieldChange[]
}

export interface FilmVersionDiff {
  added: FilmVersionStyle[]
  changed: ChangedStyleRow[]
  removed: FilmVersionStyle[]
}

/** 比对字段与展示顺序：色号 / 名称 / 印法 / 表面效果 / 目数 / 图片。 */
const DIFF_FIELDS: ReadonlyArray<{ field: DiffField; label: string }> = [
  { field: 'colorNo', label: '色号' },
  { field: 'name', label: '名称' },
  { field: 'printSide', label: '印刷方式' },
  { field: 'printOptions', label: '印法 / 工艺要求' },
  { field: 'finish', label: '色版备注' },
  { field: 'mesh', label: '目数' },
  { field: 'imageFileId', label: '图片' },
]

function styleIdOf(style: FilmVersionStyle): number {
  return Number(style.styleId)
}

/** 0 / 空值统一视为没有图片，避免 null 与 0 被当成两次变化。 */
export function styleImageId(value: number | null | undefined): number | null {
  const id = Number(value)
  return Number.isFinite(id) && id > 0 ? id : null
}

function textOf(value: string | number | null | undefined): string {
  return value === null || value === undefined ? '' : String(value).trim()
}

function meshOf(value: number | null | undefined): number | null {
  if (value === null || value === undefined) return null
  const mesh = Number(value)
  return Number.isFinite(mesh) ? mesh : null
}

/** 字段展示文本；空值用「—」，图片用「无图」。 */
export function styleFieldText(style: FilmVersionStyle, field: DiffField): string {
  if (field === 'printOptions') return printRequirementsText(style.printOptions, style.printSide || '') || '—'
  if (field === 'imageFileId') {
    const id = styleImageId(style.imageFileId)
    return id ? `#${id}` : '无图'
  }
  if (field === 'mesh') {
    const mesh = meshOf(style.mesh)
    return mesh === null ? '—' : String(mesh)
  }
  return textOf(style[field]) || '—'
}

function sameField(previous: FilmVersionStyle, current: FilmVersionStyle, field: DiffField): boolean {
  if (field === 'printOptions') return styleFieldText(previous, field) === styleFieldText(current, field)
  if (field === 'imageFileId') return styleImageId(previous.imageFileId) === styleImageId(current.imageFileId)
  if (field === 'mesh') return meshOf(previous.mesh) === meshOf(current.mesh)
  return textOf(previous[field]) === textOf(current[field])
}

function indexById(styles: FilmVersionStyle[]): Map<number, FilmVersionStyle> {
  const map = new Map<number, FilmVersionStyle>()
  for (const style of styles) {
    const styleId = styleIdOf(style)
    if (Number.isFinite(styleId) && styleId > 0 && !map.has(styleId)) map.set(styleId, style)
  }
  return map
}

/**
 * 按 styleId 比对上一版与本版：
 * 1）本版有、上一版没有 → 新增行；
 * 2）两版都有但差异字段非空 → 变更行（只保留差异字段，旧 → 新）；
 * 3）上一版有、本版没有 → 移除行（页面标注「已移除/已作废」）。
 */
export function diffFilmVersionStyles(
  previousStyles: FilmVersionStyle[] = [],
  currentStyles: FilmVersionStyle[] = [],
): FilmVersionDiff {
  const previousById = indexById(previousStyles)
  const currentById = indexById(currentStyles)
  const added = currentStyles.filter((style) => !previousById.has(styleIdOf(style)))
  const removed = previousStyles.filter((style) => !currentById.has(styleIdOf(style)))
  const changed: ChangedStyleRow[] = []
  for (const style of currentStyles) {
    const previous = previousById.get(styleIdOf(style))
    if (!previous) continue
    const changes = DIFF_FIELDS
      .filter(({ field }) => !sameField(previous, style, field))
      .map(({ field, label }): StyleFieldChange => ({
        field,
        label,
        before: styleFieldText(previous, field),
        after: styleFieldText(style, field),
        beforeImageFileId: field === 'imageFileId' ? styleImageId(previous.imageFileId) : null,
        afterImageFileId: field === 'imageFileId' ? styleImageId(style.imageFileId) : null,
      }))
    if (!changes.length) continue
    changed.push({
      styleId: styleIdOf(style),
      styleNo: textOf(style.styleNo),
      name: textOf(style.name),
      changes,
    })
  }
  return { added, changed, removed }
}
