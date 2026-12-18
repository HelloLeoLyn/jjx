import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { ref } from 'vue'
import { describe, expect, it } from 'vitest'
import type { AttachmentDocumentTypeItem } from '@/api/system/attachmentRef'
import { useAttachmentDocTypes } from '@/components/attachment/useAttachmentDocTypes'
import {
  SNAPSHOT_FILE_TYPE_EMPTY,
  snapshotDrawingRows,
  snapshotFileRows,
  snapshotFileTypeLabel,
} from '../snapshotFileType'

const documentTypes = ref<AttachmentDocumentTypeItem[]>([
  { code: 'ENGINEERING_DOC', name: '工程技术资料' },
  { code: 'CUSTOMER_DOC', name: '客户资料' },
  { code: 'ENG_STR', name: '结构图', parentCode: 'ENGINEERING_DOC' },
  { code: 'ENG_CFM', name: '确认图', parentCode: 'ENGINEERING_DOC' },
  { code: 'ENG_DD_FE', name: '刀模设计·正面刀锋图', parentCode: 'ENG_DD' },
  { code: 'ENG_PNL_DV', name: '设计图·面板', parentCode: 'ENG_PNL' },
  { code: 'ENG_EXP', name: '爆炸图', parentCode: 'ENGINEERING_DOC' },
  { code: 'ENG_PC', name: '产品彩图', parentCode: 'ENGINEERING_DOC' },
  { code: 'ENG_FLM', name: '菲林', parentCode: 'ENGINEERING_DOC' },
  { code: 'ENG_PLATE', name: '色版图', parentCode: 'ENGINEERING_DOC' },
  { code: 'CUSTOMER_DRAWING', name: '客户图纸', parentCode: 'CUSTOMER_DOC' },
])
const { secondLabelOf } = useAttachmentDocTypes(documentTypes, () => 'work_spec')

describe('发布快照图种 / 类别显示', () => {
  it('按 documentType 字典显示新快照中文类型（含客户图纸）', () => {
    const rows = snapshotFileRows([
      { attachmentId: 1, documentType: 'ENG_STR', category: null },
      { attachmentId: 2, documentType: 'ENG_CFM', category: null },
      { attachmentId: 3, documentType: 'ENG_DD_FE', category: null },
      { attachmentId: 4, documentType: 'ENG_PNL_DV', category: null },
      { attachmentId: 5, documentType: 'ENG_EXP', category: null },
      { attachmentId: 6, documentType: 'ENG_PC', category: null },
      { attachmentId: 7, documentType: 'ENG_FLM', category: null },
      { attachmentId: 8, documentType: 'ENG_PLATE', category: null },
      { attachmentId: 9, documentType: 'CUSTOMER_DRAWING', category: '客户图纸' },
    ])
    expect(rows.map((row) => snapshotFileTypeLabel(row, secondLabelOf))).toEqual([
      '结构图',
      '确认图',
      '刀模设计·正面刀锋图',
      '设计图·面板',
      '爆炸图',
      '产品彩图',
      '菲林',
      '色版图',
      '客户图纸',
    ])
  })

  it('旧只有 category 的记录原样显示，不被归到工程图片', () => {
    const rows = snapshotFileRows([
      { attachmentId: 1, category: '结构图' },
      { attachmentId: 2, category: '客户图纸' },
      { attachmentId: 3, category: '客供资料' },
    ])
    expect(rows.map((row) => snapshotFileTypeLabel(row, secondLabelOf))).toEqual([
      '结构图',
      '客户图纸',
      '客供资料',
    ])
  })

  it('documentType 优先于 category', () => {
    const row = snapshotFileRows([
      { attachmentId: 1, documentType: 'ENG_CFM', category: '结构图' },
    ])[0]
    expect(snapshotFileTypeLabel(row, secondLabelOf)).toBe('确认图')
  })

  it('无 documentType 且无 category 显示 —，未知编码显示原编码', () => {
    const rows = snapshotFileRows([
      { attachmentId: 1, category: null },
      { attachmentId: 2, documentType: 'ENG_UNKNOWN', category: null },
      { attachmentId: 3, documentType: '', category: '   ' },
    ])
    expect(rows.map((row) => snapshotFileTypeLabel(row, secondLabelOf))).toEqual([
      SNAPSHOT_FILE_TYPE_EMPTY,
      'ENG_UNKNOWN',
      SNAPSHOT_FILE_TYPE_EMPTY,
    ])
    expect(snapshotFileTypeLabel({ documentType: 'ENG_STR' }, () => '')).toBe('ENG_STR')
  })

  it('旧 DRAWING 条目按同一行结构映射，documentType 优先、无类型时回退 operationRef', () => {
    const rows = snapshotDrawingRows([
      {
        resourceType: 'DRAWING',
        sourceId: 10,
        operationRef: '结构图',
        contentHash: 'h1',
        snapshotJson: JSON.stringify({ attachmentId: 10, fileName: 'old.jpg', category: '结构图' }),
      },
      {
        resourceType: 'DRAWING',
        sourceId: 11,
        operationRef: '结构图',
        contentHash: 'h2',
        snapshotJson: JSON.stringify({
          attachmentId: 11,
          fileName: 'confirm.jpg',
          documentType: 'ENG_CFM',
        }),
      },
      {
        resourceType: 'DRAWING',
        sourceId: 12,
        operationRef: '',
        snapshotJson: '{broken',
      },
      { resourceType: 'SPEC_JSON', sourceId: 99, snapshotJson: '{}' },
    ])
    expect(rows).toHaveLength(3)
    expect(rows.map((row) => snapshotFileTypeLabel(row, secondLabelOf))).toEqual([
      '结构图',
      '确认图',
      SNAPSHOT_FILE_TYPE_EMPTY,
    ])
    expect(rows[0]).toMatchObject({ id: 10, hash: 'h1', fileName: 'old.jpg' })
    expect(rows[1]).toMatchObject({ id: 11, hash: 'h2', fileName: 'confirm.jpg' })
  })

  it('详情页与抽屉使用同一快照行映射与显示函数', () => {
    for (const file of ['ProductSpecDetail.vue', 'ProductSpecDrawer.vue']) {
      const source = readFileSync(resolve(process.cwd(), 'src/components/product', file), 'utf8')
      expect(source).toContain('snapshotFileRows(snapshot.files)')
      expect(source).toContain('snapshotDrawingRows(items)')
      expect(source).toContain('snapshotFileTypeLabelOf(row)')
      expect(source).not.toContain("ref: f.category || ''")
      expect(source).not.toContain("row.ref || '-'")
    }
  })
})
