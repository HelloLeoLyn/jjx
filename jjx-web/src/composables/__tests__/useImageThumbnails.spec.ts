/**
 * 缩略图 composable 的退化路径（任务 dev-20261205-023）。
 * jsdom 没有 indexedDB / createImageBitmap，正好验证「不可用时回退原图、不重复下载」。
 */
import { describe, expect, it, vi } from 'vitest'

const requestGet = vi.hoisted(() => vi.fn())

vi.mock('@/utils/request', () => ({ default: { get: requestGet } }))
vi.mock('@/api/system/attachment', () => ({
  attachmentApi: { downloadUrl: (id: number) => `/api/system/attachment/download/${id}` },
}))

import { useImageThumbnails } from '../useImageThumbnails'

function flush() {
  return new Promise((resolve) => setTimeout(resolve, 10))
}

describe('useImageThumbnails', () => {
  it('原图不大于目标宽度时直接用原图，不额外下载', () => {
    requestGet.mockClear()
    const { urlOf } = useImageThumbnails(320)
    expect(urlOf(7, 320, 200)).toBe('/api/system/attachment/download/7')
    expect(requestGet).not.toHaveBeenCalled()
  })

  it('缺少原始宽度（老数据 image_width 为空）仍走降采样，不让整张原图参与解码', async () => {
    requestGet.mockReset()
    requestGet.mockResolvedValue(new Blob(['fake-image-bytes']))
    const { urlOf } = useImageThumbnails(160)
    expect(urlOf(8, 160)).toBe('')
    await flush()
    expect(requestGet).toHaveBeenCalledTimes(1)
    // createImageBitmap 不存在 → 回退原图，页面不空白。
    expect(urlOf(8, 160)).toBe('/api/system/attachment/download/8')
  })

  it('大图首次返回空串并只下载一次；浏览器无法降采样时回退原图', async () => {
    requestGet.mockReset()
    requestGet.mockResolvedValue(new Blob(['fake-image-bytes']))
    const { urlOf } = useImageThumbnails(320)
    expect(urlOf(9, 320, 6142)).toBe('')
    await flush()
    expect(requestGet).toHaveBeenCalledTimes(1)
    // createImageBitmap 不存在 → shrink 返回 null → 回退原图，页面不空白。
    expect(urlOf(9, 320, 6142)).toBe('/api/system/attachment/download/9')
    await flush()
    expect(requestGet).toHaveBeenCalledTimes(1)
  })
})
