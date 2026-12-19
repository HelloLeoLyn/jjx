import { describe, expect, it, vi } from 'vitest'

const http = vi.hoisted(() => ({
  get: vi.fn(),
  post: vi.fn(() => Promise.resolve({})),
  put: vi.fn(),
  delete: vi.fn(),
}))

vi.mock('@/utils/request', () => ({ default: http }))

import { materialCategoryApi } from '../materialCategory'

describe('物料分类新增 payload', () => {
  it('只提交 CategorySaveDTO 字段，不携带 categoryLevel/categoryId', async () => {
    http.post.mockClear()
    await materialCategoryApi.add({
      parentId: 17,
      categoryCode: 'RAW_AUX_PROTECT',
      categoryName: '保护膜',
      modelPrefix: 'PF',
      categoryLevel: 4,
      sortOrder: 2,
      status: '1',
      remark: '备注',
      categoryId: 23,
    } as any)

    expect(http.post).toHaveBeenCalledTimes(1)
    const payload = http.post.mock.calls[0][1]
    expect(payload).toMatchObject({
      parentId: 17,
      categoryCode: 'RAW_AUX_PROTECT',
      categoryName: '保护膜',
      modelPrefix: 'PF',
      sortOrder: 2,
      status: '1',
      remark: '备注',
    })
    expect(payload).not.toHaveProperty('categoryLevel')
    expect(payload).not.toHaveProperty('categoryId')
  })
})
