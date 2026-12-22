/**
 * 卡 dev-20261222-004：StyleFormDialog 临时图片模式。
 * 覆盖：图片先上传为 TEMP 草稿并返回 imageFileId；上传失败保留待保存图片可重试；
 * 非图片类型被拒绝；移除图片返回清空标记；临时模式不创建/更新正式样式。
 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, shallowMount } from '@vue/test-utils'
import StyleFormDialog from '@/views/product/film/model/components/StyleFormDialog.vue'

const msgs = vi.hoisted(() => ({ success: vi.fn(), warning: vi.fn(), error: vi.fn() }))
const refs = vi.hoisted(() => ({
  tempUpload: vi.fn(),
  drafts: vi.fn(),
  removeDraft: vi.fn(),
}))
const attachments = vi.hoisted(() => ({
  downloadUrl: vi.fn((id: number) => `/image/${id}`),
  upload: vi.fn(),
}))
const filmApi = vi.hoisted(() => ({
  createStyle: vi.fn(),
  updateStyle: vi.fn(),
  styleDetail: vi.fn(),
  styleEditable: vi.fn(),
  films: vi.fn(),
}))
vi.mock('element-plus', async (importOriginal) => ({
  ...(await importOriginal<typeof import('element-plus')>()),
  ElMessage: msgs,
  ElMessageBox: { confirm: vi.fn() },
}))
vi.mock('@/api/system/attachmentRef', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/system/attachmentRef')>()
  return { ...actual, attachmentRefApi: { ...actual.attachmentRefApi, ...refs } }
})
vi.mock('@/api/system/attachment', () => ({ attachmentApi: attachments }))
vi.mock('@/api/product/film', () => ({ filmModelApi: filmApi }))
vi.mock('@/api/product', () => ({
  listProductPage: vi.fn(async () => ({ data: { records: [] } })),
  searchProduct: vi.fn(),
}))

let wrapper: ReturnType<typeof shallowMount> | null = null
beforeEach(() => {
  vi.clearAllMocks()
  vi.stubGlobal(
    'URL',
    class extends globalThis.URL {
      static createObjectURL = vi.fn(() => 'blob:style-preview')
      static revokeObjectURL = vi.fn()
    }
  )
  refs.tempUpload.mockResolvedValue({ data: 91 })
})
afterEach(() => {
  wrapper?.unmount()
  wrapper = null
  vi.unstubAllGlobals()
})
function mountDialog() {
  wrapper = shallowMount(StyleFormDialog, { props: { imageOnly: true } })
  return (wrapper.vm as any).$.setupState
}
function imageFile(name = 'style.png', type = 'image/png') {
  return new File(['image-bytes'], name, { type })
}

describe('样式图片临时草稿上传（dev-20261222-004）', () => {
  it('未保存路线行上传图片，不带 styleId 也能生成临时附件并回传 imageFileId', async () => {
    const state = mountDialog()
    state.openDraftImage({ productId: 1, draftKey: 'route-key-000000000001' })
    expect(state.dialogVisible).toBe(true)
    state.onFileChange({ raw: imageFile() })
    await state.save()
    await flushPromises()
    expect(refs.tempUpload).toHaveBeenCalledWith(
      expect.any(File),
      expect.stringMatching(/^rp-[A-Za-z0-9-]{16,}$/),
      undefined,
      null,
      { sourceType: 'film-style', productId: 1, draftKey: 'route-key-000000000001' }
    )
    expect(wrapper!.emitted('saved')![0][0]).toMatchObject({
      styleId: 0,
      draft: true,
      draftKey: 'route-key-000000000001',
      imageFileId: 91,
    })
    expect(filmApi.createStyle).not.toHaveBeenCalled()
    expect(filmApi.updateStyle).not.toHaveBeenCalled()
    expect(state.dialogVisible).toBe(false)
  })

  it('上传失败保留待上传图片和弹窗，可重试且不产生正式样式', async () => {
    const state = mountDialog()
    state.openDraftImage({ productId: 1, draftKey: 'route-key-000000000001' })
    state.onFileChange({ raw: imageFile() })
    refs.tempUpload.mockRejectedValueOnce(new Error('图片上传失败：网络中断'))
    await state.save()
    expect(msgs.error).toHaveBeenCalledWith('图片上传失败：网络中断')
    expect(state.dialogVisible).toBe(true)
    expect(state.pendingImage).not.toBeNull()
    expect(wrapper!.emitted('saved')).toBeUndefined()
    await state.save()
    await flushPromises()
    expect(refs.tempUpload).toHaveBeenCalledTimes(2)
    expect(wrapper!.emitted('saved')![0][0]).toMatchObject({ imageFileId: 91, draft: true })
  })

  it('非图片类型被拒绝，不发起上传', async () => {
    const state = mountDialog()
    state.openDraftImage({ productId: 1, draftKey: 'route-key-000000000001' })
    state.onFileChange({ raw: imageFile('style.txt', 'text/plain') })
    expect(msgs.warning).toHaveBeenCalledWith('请选择图片文件')
    expect(state.pendingImage).toBeNull()
    await state.save()
    expect(refs.tempUpload).not.toHaveBeenCalled()
    expect(msgs.warning).toHaveBeenCalledWith('请选择样式图片')
  })

  it('移除已上传图片时回传清空标记，不调用上传接口', async () => {
    const state = mountDialog()
    state.openDraftImage({
      productId: 1,
      draftKey: 'route-key-000000000001',
      imageFileId: 91,
    })
    expect(attachments.downloadUrl).toHaveBeenCalledWith(91)
    state.clearImage()
    await state.save()
    expect(refs.tempUpload).not.toHaveBeenCalled()
    expect(wrapper!.emitted('saved')![0][0]).toMatchObject({
      draft: true,
      imageFileId: null,
      clearImage: true,
    })
  })

  it('重新打开已有临时图片时回显预览，再次保存不重复上传', async () => {
    const state = mountDialog()
    state.openDraftImage({
      productId: 1,
      draftKey: 'route-key-000000000001',
      imageFileId: 91,
    })
    expect(state.imagePreview).toBe('/image/91')
    await state.save()
    expect(refs.tempUpload).not.toHaveBeenCalled()
    expect(wrapper!.emitted('saved')![0][0]).toMatchObject({ imageFileId: 91, draft: true })
    expect(filmApi.createStyle).not.toHaveBeenCalled()
  })
})
