import { DrawingFileRoleEnum } from '@/enums/product/drawing'

/** 刀模图纸附件（sys_attachment 字段子集）。 */
export interface DieDrawingFile {
  id: number
  fileName?: string | null
  fileSize?: number | string | null
  fileType?: string | null
  fileRole?: string | null
  drawingNo?: string | null
  createBy?: string | null
  createTime?: string | null
}

/** 一行 = 一张图纸：原图 + 派生预览；没有图纸编号的历史上传各自成行。 */
export interface DieDrawingRow {
  key: string
  fileName: string
  fileSize?: number | string | null
  createBy?: string | null
  createTime?: string | null
  /** 下载原件；成对时是原图（EMF 等不能内联预览的格式）。 */
  original: DieDrawingFile | null
  /** 浏览器可内联预览的文件；没有可预览格式时为 null。 */
  preview: DieDrawingFile | null
  /** 删除该行时一起处理的文件（原图 + 预览）。 */
  files: DieDrawingFile[]
  /** 原图与预览同时存在。 */
  pair: boolean
}

/** 与后端 AttachmentDownloadService 的内联白名单一致：只有这些类型在浏览器里直接打开。 */
const INLINE_MIME_TYPES = new Set([
  'application/pdf',
  'image/png',
  'image/jpeg',
  'image/gif',
  'image/webp',
  'image/bmp',
])

export function canPreviewInline(file?: DieDrawingFile | null): boolean {
  return !!file?.fileType && INLINE_MIME_TYPES.has(file.fileType)
}

function makeRow(
  key: string,
  original: DieDrawingFile | null,
  print: DieDrawingFile | null
): DieDrawingRow | null {
  const primary = original || print
  if (!primary) return null
  return {
    key,
    fileName: primary.fileName || `附件${primary.id}`,
    fileSize: primary.fileSize,
    createBy: primary.createBy,
    createTime: primary.createTime,
    original,
    preview: print || (canPreviewInline(original) ? original : null),
    files: [original, print].filter((file): file is DieDrawingFile => !!file),
    pair: !!(original && print),
  }
}

function makeSingle(key: string, file: DieDrawingFile): DieDrawingRow {
  return {
    key,
    fileName: file.fileName || `附件${file.id}`,
    fileSize: file.fileSize,
    createBy: file.createBy,
    createTime: file.createTime,
    original: file,
    preview: canPreviewInline(file) ? file : null,
    files: [file],
    pair: false,
  }
}

/**
 * 把附件列表按「图纸」合并成行。
 * 补导的一对原图(ORIGINAL)/预览(PRINT)共享 drawing_no，合并为一行；
 * 手动上传的历史附件没有 drawing_no，各自成行，不按文件名猜测归属。
 */
export function buildDieDrawingRows(files: DieDrawingFile[]): DieDrawingRow[] {
  const groups = new Map<string, DieDrawingFile[]>()
  const order: string[] = []
  for (const file of files) {
    const drawingNo = (file.drawingNo || '').trim()
    const key = drawingNo ? `no:${drawingNo}` : `file:${file.id}`
    const group = groups.get(key)
    if (group) group.push(file)
    else {
      groups.set(key, [file])
      order.push(key)
    }
  }

  const rows: DieDrawingRow[] = []
  for (const key of order) {
    const group = groups.get(key) as DieDrawingFile[]
    const original =
      group.find((file) => file.fileRole === DrawingFileRoleEnum.ORIGINAL.value) || null
    const print = group.find((file) => file.fileRole === DrawingFileRoleEnum.PRINT.value) || null
    const merged = makeRow(key, original, print)
    const consumed = new Set<number>()
    if (merged) {
      rows.push(merged)
      merged.files.forEach((file) => consumed.add(file.id))
    }
    for (const file of group) {
      if (!consumed.has(file.id)) rows.push(makeSingle(`file:${file.id}`, file))
    }
  }
  return rows
}
