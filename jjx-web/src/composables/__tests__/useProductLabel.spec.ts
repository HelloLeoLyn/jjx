import { beforeEach, describe, expect, it, vi } from 'vitest'
import { ensureProductLabels, productLabel } from '../useProductLabel'

const infoMock = vi.hoisted(() => vi.fn())

vi.mock('@/api/product', () => ({ productApi: { info: infoMock } }))

beforeEach(() => {
  infoMock.mockReset()
})

describe('产品显示名缓存', () => {
  it('按 productId 拉取并缓存产品编码+名称', async () => {
    infoMock.mockResolvedValue({ data: { productId: 101, productCode: 'P-101', productName: '盒' } })

    await ensureProductLabels([101])
    await ensureProductLabels([101])

    expect(productLabel(101)).toBe('P-101 盒')
    expect(infoMock).toHaveBeenCalledTimes(1)
  })

  it('空 productId 显示未指定，加载失败回退 #id', async () => {
    infoMock.mockRejectedValue(new Error('not found'))

    await ensureProductLabels([202])

    expect(productLabel(null)).toBe('未指定')
    expect(productLabel(undefined)).toBe('未指定')
    expect(productLabel(202)).toBe('#202')
  })
})
