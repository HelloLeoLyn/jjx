import { describe, expect, it } from 'vitest'
import { ref } from 'vue'
import type { AttachmentDocumentTypeItem } from '@/api/system/attachmentRef'
import {
  restrictDocumentTypeCategoriesForSource,
  typeBelongsToCategory,
  useAttachmentDocTypes,
} from '../useAttachmentDocTypes'

const dictionary = [
  { code: 'ENGINEERING_DOC', name: '工程技术资料', isActive: 1 },
  {
    code: 'ENG_PNL', name: '面板', isActive: 1,
    parentCode: 'ENGINEERING_DOC', sources: ['work_spec'],
  },
  {
    code: 'ENG_PNL_PM', name: '印刷主图·面板', isActive: 1,
    parentCode: 'ENG_PNL', sources: ['work_spec', 'sales_order'],
  },
  {
    code: 'ENG_PNL_FV', name: '正视图·面板', isActive: 1,
    parentCode: 'ENG_PNL', sources: ['work_spec'],
  },
  {
    code: 'ENG_STR', name: '结构图', isActive: 1,
    parentCode: 'ENGINEERING_DOC', sources: ['work_spec'],
  },
  { code: 'CUSTOMER_DOC', name: '客供资料', isActive: 1 },
  {
    code: 'CUSTOMER_DRAWING', name: '客户图纸', isActive: 1,
    parentCode: 'CUSTOMER_DOC', sources: ['work_spec', 'sales_order'],
  },
] as AttachmentDocumentTypeItem[]

describe('三级资料类型判定（dev-20261211-019）', () => {
  it('叶子按祖先链归属工程技术资料，分组节点不作为可选类型', () => {
    expect(typeBelongsToCategory(dictionary, 'ENG_PNL_PM', 'ENGINEERING_DOC')).toBe(true)
    expect(
      typeBelongsToCategory(dictionary, 'ENG_PNL_PM', 'ENGINEERING_DOC', { leafOnly: true }),
    ).toBe(true)
    expect(
      typeBelongsToCategory(dictionary, 'ENG_PNL', 'ENGINEERING_DOC', { leafOnly: true }),
    ).toBe(false)
    expect(typeBelongsToCategory(dictionary, 'CUSTOMER_DRAWING', 'ENGINEERING_DOC')).toBe(false)
    expect(typeBelongsToCategory(dictionary, 'NOT_IN_DICT', 'ENGINEERING_DOC')).toBe(false)

    const model = useAttachmentDocTypes(ref(dictionary), () => 'work_spec')
    expect(model.selectableTypes.value.map((type) => type.code)).toEqual([
      'ENG_PNL_PM',
      'ENG_PNL_FV',
      'ENG_STR',
      'CUSTOMER_DRAWING',
    ])
  })

  it('销售订单仅开放客户资料和商务资料且保留其它类型名称', () => {
    const restricted = restrictDocumentTypeCategoriesForSource(
      dictionary,
      'sales_order',
      ['CUSTOMER_DOC', 'BUSINESS_DOC'],
    )

    expect(restricted.find((type) => type.code === 'ENG_PNL_PM')?.name).toBe('印刷主图·面板')
    expect(restricted.find((type) => type.code === 'ENG_PNL_PM')?.sources).toEqual(['work_spec'])
    expect(restricted.find((type) => type.code === 'CUSTOMER_DRAWING')?.sources).toEqual([
      'work_spec',
      'sales_order',
    ])
  })
})
