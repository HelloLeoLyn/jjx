import { describe, expect, it } from 'vitest'
import { buildDieDrawingRows, canPreviewInline, type DieDrawingFile } from '../drawingRows'

let seq = 0
function file(overrides: Partial<DieDrawingFile> = {}): DieDrawingFile {
  seq += 1
  return {
    id: seq,
    fileName: `文件${seq}`,
    fileType: 'image/png',
    fileRole: null,
    drawingNo: null,
    fileSize: 100,
    createBy: 'Codex',
    createTime: '2026-12-04 12:26:26',
    ...overrides,
  }
}

describe('刀模图纸按原图与预览合并成行', () => {
  it('同一图纸编号的 EMF 原图与 PNG 预览合并为一行，预览取 PNG、下载保留原图', () => {
    const original = file({ id: 11, fileName: 'DM-000622_第815行_刀模详情_原图.emf', fileType: 'image/x-emf', fileRole: 'ORIGINAL', drawingNo: 'DM-000622-XLSX-abc123', fileSize: 10288 })
    const preview = file({ id: 12, fileName: 'DM-000622_第815行_刀模详情_预览.png', fileType: 'image/png', fileRole: 'PRINT', drawingNo: 'DM-000622-XLSX-abc123', fileSize: 83702 })

    const rows = buildDieDrawingRows([original, preview])

    expect(rows).toHaveLength(1)
    expect(rows[0]).toMatchObject({ pair: true, fileName: original.fileName, fileSize: 10288 })
    expect(rows[0].original?.id).toBe(11)
    expect(rows[0].preview?.id).toBe(12)
    expect(rows[0].files.map((item) => item.id)).toEqual([11, 12])
  })

  it('只有 PNG 原图时仍是一行，原图本身可预览，不伪造第二条', () => {
    const png = file({ id: 21, fileName: 'DM-001234_第7行_刀模详情_原图.png', fileType: 'image/png', fileRole: 'ORIGINAL', drawingNo: 'DM-001234-XLSX-def456' })

    const rows = buildDieDrawingRows([png])

    expect(rows).toHaveLength(1)
    expect(rows[0]).toMatchObject({ pair: false })
    expect(rows[0].original?.id).toBe(21)
    expect(rows[0].preview?.id).toBe(21)
    expect(rows[0].files.map((item) => item.id)).toEqual([21])
  })

  it('只有 EMF 原图时不提供预览，只保留下载', () => {
    const emf = file({ id: 31, fileName: 'DM-000001_第1行_刀模详情_原图.emf', fileType: 'image/x-emf', fileRole: 'ORIGINAL', drawingNo: 'DM-000001-XLSX-001' })

    const rows = buildDieDrawingRows([emf])

    expect(rows).toHaveLength(1)
    expect(rows[0].preview).toBeNull()
    expect(rows[0].pair).toBe(false)
  })

  it('历史手动上传没有图纸编号，各占一行，不按文件名猜测合并', () => {
    const first = file({ id: 41, fileName: '旧图A.jpg', fileType: 'image/jpeg' })
    const second = file({ id: 42, fileName: '旧图B.jpg', fileType: 'image/jpeg' })

    const rows = buildDieDrawingRows([first, second])

    expect(rows).toHaveLength(2)
    expect(rows.map((row) => row.fileName)).toEqual(['旧图A.jpg', '旧图B.jpg'])
    expect(rows.every((row) => !row.pair)).toBe(true)
  })

  it('同一刀模的多张图纸各自成行，顺序沿用附件列表', () => {
    const a1 = file({ id: 51, fileName: 'A_原图.emf', fileType: 'image/x-emf', fileRole: 'ORIGINAL', drawingNo: 'A' })
    const a2 = file({ id: 52, fileName: 'A_预览.png', fileType: 'image/png', fileRole: 'PRINT', drawingNo: 'A' })
    const b1 = file({ id: 53, fileName: 'B_原图.emf', fileType: 'image/x-emf', fileRole: 'ORIGINAL', drawingNo: 'B' })
    const b2 = file({ id: 54, fileName: 'B_预览.png', fileType: 'image/png', fileRole: 'PRINT', drawingNo: 'B' })

    const rows = buildDieDrawingRows([b1, b2, a1, a2])

    expect(rows.map((row) => row.fileName)).toEqual(['B_原图.emf', 'A_原图.emf'])
    expect(rows.map((row) => row.files.length)).toEqual([2, 2])
  })

  it('同编号出现多余文件时单独成行，既不隐藏也不误挂', () => {
    const original = file({ id: 61, fileName: 'C_原图.emf', fileType: 'image/x-emf', fileRole: 'ORIGINAL', drawingNo: 'C' })
    const preview = file({ id: 62, fileName: 'C_预览.png', fileType: 'image/png', fileRole: 'PRINT', drawingNo: 'C' })
    const extra = file({ id: 63, fileName: 'C_补传.emf', fileType: 'image/x-emf', fileRole: 'ORIGINAL', drawingNo: 'C' })

    const rows = buildDieDrawingRows([original, preview, extra])

    expect(rows).toHaveLength(2)
    expect(rows[0].files.map((item) => item.id)).toEqual([61, 62])
    expect(rows[1].files.map((item) => item.id)).toEqual([63])
  })

  it('内联预览白名单与后端一致：EMF 不可预览，PDF/常见图片可预览', () => {
    expect(canPreviewInline(file({ fileType: 'image/x-emf' }))).toBe(false)
    expect(canPreviewInline(file({ fileType: 'application/pdf' }))).toBe(true)
    expect(canPreviewInline(file({ fileType: 'image/png' }))).toBe(true)
    expect(canPreviewInline(file({ fileType: null }))).toBe(false)
  })
})
