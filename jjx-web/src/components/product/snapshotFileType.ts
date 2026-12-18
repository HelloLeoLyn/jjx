/**
 * 作业规范发布快照「图种 / 类别」显示（dev-20261218-023）。
 *
 * 显示优先级：
 *   documentType（新上传写入的二级类型编码，按附件资料类型字典转中文）
 *   > category（历史图种中文值，原样显示）
 *   > '—'
 *
 * 不在前端硬编码类型表：中文名来自 /system/attachment/refs/document-types；
 * 字典里查不到的编码原样显示，不把未知类型误归到某个工程图片类型。
 */
export const SNAPSHOT_FILE_TYPE_EMPTY = '—'

export interface SnapshotFileTypeFields {
  documentType?: string | null
  category?: string | null
}

export interface SnapshotFileRow extends SnapshotFileTypeFields {
  id: number | undefined
  hash: string
  fileName: string | null
}

/** 快照文件（DOCSET_JSON.files）→ 快照表格行；保留原始类型，等字典异步返回后显示中文。 */
export function snapshotFileRows(files: unknown): SnapshotFileRow[] {
  if (!Array.isArray(files)) return []
  return files.map((file: any) => ({
    id: file?.attachmentId,
    documentType: stringOf(file?.documentType),
    category: stringOf(file?.category),
    hash: stringOf(file?.sha256),
    fileName: stringOf(file?.fileName) || null,
  }))
}

/** 旧发布版本 DRAWING 条目 → 同形状快照表格行。 */
export function snapshotDrawingRows(items: unknown): SnapshotFileRow[] {
  if (!Array.isArray(items)) return []
  return items
    .filter((item: any) => item?.resourceType === 'DRAWING')
    .map((item: any) => {
      const snapshot = parseJsonObject(item?.snapshotJson)
      const operationRef = stringOf(item?.operationRef)
      return {
        id: item?.sourceId,
        documentType: stringOf(snapshot?.documentType),
        category: operationRef || stringOf(snapshot?.category),
        hash: stringOf(item?.contentHash),
        fileName: stringOf(snapshot?.fileName) || null,
      }
    })
}

/** 图种 / 类别显示：documentType 字典名 > category 原值 > '—'。 */
export function snapshotFileTypeLabel(
  file: SnapshotFileTypeFields | null | undefined,
  documentTypeLabelOf: (code: string) => string | null | undefined,
): string {
  const documentType = stringOf(file?.documentType)
  if (documentType) {
    const label = stringOf(documentTypeLabelOf(documentType))
    return label || documentType
  }
  return stringOf(file?.category) || SNAPSHOT_FILE_TYPE_EMPTY
}

function stringOf(value: unknown): string {
  return typeof value === 'string' ? value.trim() : ''
}

function parseJsonObject(raw: unknown): Record<string, any> | null {
  if (typeof raw !== 'string' || !raw) return null
  try {
    const parsed = JSON.parse(raw)
    return parsed && typeof parsed === 'object' && !Array.isArray(parsed) ? parsed : null
  } catch {
    return null
  }
}
