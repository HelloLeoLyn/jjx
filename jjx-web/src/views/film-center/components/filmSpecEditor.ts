import type { FilmStyleLibraryRow } from '@/api/product/film'
import type { FilmDraftStyle } from '../mock'

/** 新建 / 编辑菲林规范共用的编辑模式。 */
export type FilmSpecMode = 'create' | 'edit'

/** 新建菲林规范的产品候选（与后端未建档产品列表结构一致）。 */
export interface FilmSpecProductCandidate {
  productId: number
  code: string
  name: string
}

export const ARCHIVED_PRODUCT_MESSAGE = '该产品已建立菲林规范，不能重复建档'

/** imageRevision 只用于换 key 重挂载图片操作组件，跟随页面既有写法存在行对象上。 */
export type FilmStyleEditorRow = FilmDraftStyle & {
  imageRevision?: number
  /** 已落库色版行才有色版号；新建未保存行可为空。 */
  styleNo?: string
  /** 手动共版组：仅已保存色版行由后端返回；系统不比较图案、颜色或状态。 */
  coPlateGroupId?: number | null
  coPlateLabel?: string
  /**
   * 未保存的待定共版（任务码 dev-20261222-022）：目标可为已有色版（styleId）或本表单另一行（rowKey），
   * 保存/建档/定版时随行提交，由后端在建出色版行后写入共版组。
   */
  coPlateTargetStyleId?: number
  coPlateTargetRowKey?: number
  coPlateTargetLabel?: string
  /** 色号档案返回的非持久化色组；仅用于名称为空时自动带入，不进入保存载荷。 */
  colorGroups?: string[]
}

/** 编辑菲林规范的行，比新建行多出版本色版号和原图地址（用于判断图案是否变化）。 */
export type FilmEditStyleRow = FilmStyleEditorRow & { styleNo?: string; originalImage?: string }

/** 新建一行空白色版行；新建与编辑沿用同一份默认值。 */
export function newFilmStyleRow(key: number): FilmStyleEditorRow {
  return { key, name: '', colorNo: '', inkNo: '', printMethod: '', surface: '', mesh: 300, image: '' }
}

/** 复制当前行：来源色版号不继承，名称加副本后缀，图片操作组件重挂载。 */
export function copyFilmStyleRow(row: FilmStyleEditorRow, key: number): FilmEditStyleRow {
  return {
    ...row,
    styleId: undefined,
    styleNo: undefined,
    key,
    name: `${row.name || '色版'}副本`,
    imageRevision: undefined,
    coPlateGroupId: undefined,
    coPlateLabel: undefined,
    coPlateTargetStyleId: undefined,
    coPlateTargetRowKey: undefined,
    coPlateTargetLabel: undefined,
    inkHistory: row.inkHistory ? [...row.inkHistory] : undefined,
  }
}

/** 从色版库挑选的只读主数据转换成当前表单的新行；来源 styleId 只留在页面映射里，不写进行对象。 */
export function filmStyleRowFromLibrary(source: FilmStyleLibraryRow, key: number): FilmStyleEditorRow {
  return {
    key,
    name: source.name || '',
    colorNo: source.colorNo || '',
    inkNo: source.inkNo || '',
    printMethod: source.printSide || '',
    printOptions: source.printOptions,
    surface: source.finish || '',
    mesh: Number(source.mesh) > 0 ? Number(source.mesh) : 300,
    image: '',
  }
}

/** 录入行：只把有名称、色号或图案的行当作有效行。 */
export function activeFilmStyleRows<T extends FilmStyleEditorRow>(rows: T[]): T[] {
  return rows.filter((row) => Boolean(row.name.trim() || row.colorNo.trim() || row.image))
}

/**
 * 新建 / 编辑共用行校验，返回首个错误提示；空串表示通过。
 * 新建所有行都要有图案；编辑已有色版行沿用库中图案，新增行才要求上传。
 */
export function validateFilmStyleRows(rows: FilmStyleEditorRow[], mode: FilmSpecMode): string {
  const active = activeFilmStyleRows(rows)
  if (!active.length) return mode === 'create' ? '至少录一个色版行' : '至少保留一个色版行'
  for (let index = 0; index < active.length; index += 1) {
    const row = active[index]
    if (!row.name.trim()) return `第 ${index + 1} 行请填写色版名称`
    if (!row.colorNo.trim()) return `第 ${index + 1} 行请填写色号`
    if (mode === 'create' ? !row.image : !row.styleId && !row.image) {
      return `第 ${index + 1} 行请上传色版图案`
    }
    if (row.coPlateTargetRowKey != null && !active.some((item) => item.key === row.coPlateTargetRowKey && item.key !== row.key)) {
      return `第 ${index + 1} 行共版目标色版行已删除，请重新选择`
    }
    if (row.coPlateTargetStyleId != null && row.styleId != null && Number(row.styleId) === row.coPlateTargetStyleId) {
      return `第 ${index + 1} 行不能与本条色版自己共版`
    }
  }
  return ''
}

/** 待定共版目标转成后端字段：本表单行按提交行下标，已有色版按 styleId。 */
export function filmCoPlatePayload(
  row: FilmStyleEditorRow,
  index: number,
  rows: FilmStyleEditorRow[]
): { coPlateStyleId?: number; coPlateRowIndex?: number } {
  if (row.coPlateTargetRowKey != null) {
    const targetIndex = rows.findIndex((item) => item.key === row.coPlateTargetRowKey)
    if (targetIndex < 0) throw new Error('共版目标色版行已删除，请重新选择')
    if (targetIndex === index) throw new Error('不能与本条色版自己共版')
    return { coPlateRowIndex: targetIndex }
  }
  if (row.coPlateTargetStyleId != null) {
    if (row.styleId != null && Number(row.styleId) === row.coPlateTargetStyleId) {
      throw new Error('不能与本条色版自己共版')
    }
    return { coPlateStyleId: row.coPlateTargetStyleId }
  }
  return {}
}

/** 行主数据到后端提交字段的统一映射；保留既有 printSide / printOptions / finish / mesh 语义。 */
export function filmStylePayload(row: FilmStyleEditorRow, options: { includeStyleId?: boolean } = {}) {
  return {
    ...(options.includeStyleId ? { styleId: row.styleId ? Number(row.styleId) : undefined } : {}),
    name: row.name.trim(),
    colorNo: row.colorNo.trim(),
    inkNo: row.inkNo?.trim() || undefined,
    printSide: row.printMethod || undefined,
    printOptions: row.printOptions || undefined,
    finish: row.surface.trim() || undefined,
    mesh: Number(row.mesh) > 0 ? Number(row.mesh) : undefined,
  }
}

/** 色版行自动名称（任务码 dev-20261223-016）：印刷方向 + 该色号全部色组；按档案顺序直接拼接，不补“色”。 */
export function filmStyleNameFromColorGroups(direction: string | null | undefined, groups?: string[] | null): string {
  const prefix = String(direction || '').trim()
  if (!prefix || !Array.isArray(groups)) return ''
  const labels: string[] = []
  for (const group of groups) {
    const label = String(group || '').trim()
    if (label && !labels.includes(label)) labels.push(label)
  }
  return labels.length ? `${prefix}${labels.join('')}` : ''
}
