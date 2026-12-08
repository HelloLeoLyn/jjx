import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import FilmSplitDialog from '../components/FilmSplitDialog.vue'

const api = vi.hoisted(() => ({
  copyEngineering: vi.fn(),
  splitPhysical: vi.fn(),
}))
const messages = vi.hoisted(() => ({ warning: vi.fn(), success: vi.fn(), error: vi.fn() }))
const confirm = vi.hoisted(() => vi.fn())

vi.mock('@/api/product/film', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/product/film')>()
  return { ...actual, filmModelApi: { ...actual.filmModelApi, copyEngineering: api.copyEngineering, splitPhysical: api.splitPhysical } }
})
vi.mock('@/api/system/attachment', () => ({
  attachmentApi: { downloadUrl: (id: number) => `/api/system/attachment/download/${id}` },
}))
vi.mock('element-plus', async (original) => ({
  ...(await original<typeof import('element-plus')>()),
  ElMessage: messages,
  ElMessageBox: { confirm },
}))

const copy = {
  copyId: 9,
  copyNo: 'FC-2612-0009',
  status: 'AVAILABLE',
  revision: 3,
  filmId: null,
  impositionNo: 'IM-2612-0001',
  filmNo: null,
  covers: [
    { styleId: 11, productId: 1, productCode: 'YL-001-MEOO', productName: '抽屉盒' },
    { styleId: 21, productId: 2, productCode: 'YL-002-MEOO', productName: '手提袋' },
  ],
}

const detail = {
  copyId: 9,
  copyNo: 'FC-2612-0009',
  status: 'AVAILABLE',
  revision: 3,
  filmId: null,
  impositionNo: 'IM-2612-0001',
  designFileId: 501,
  styles: [
    { styleId: 11, styleNo: 'ST-11', name: '覆黑', colorNo: 'PANTONE-1', productId: 1 },
    { styleId: 21, styleNo: 'ST-21', name: '覆膜', colorNo: 'PANTONE-2', productId: 2 },
  ],
}

const global = {
  directives: { loading: {} },
  stubs: {
    AppDialog: { props: ['modelValue', 'title'], template: '<section v-if="modelValue"><slot /><slot name="footer" /></section>' },
    FilmImageCropDialog: true,
  },
}

function mountDialog() {
  return mount(FilmSplitDialog, {
    props: { modelValue: true, copy },
    global,
  })
}

beforeEach(() => {
  api.copyEngineering.mockReset().mockResolvedValue({ data: { ...detail } })
  api.splitPhysical.mockReset().mockResolvedValue({ data: { motherCopyId: 9, motherStatus: 'EXHAUSTED', childCopyIds: [100] } })
  messages.warning.mockReset()
  messages.success.mockReset()
  messages.error.mockReset()
  confirm.mockReset().mockResolvedValue('confirm')
})

describe('实物拆片弹窗', () => {
  it('拼版片（filmId 为空）可拆且无图时允许提交', async () => {
    const wrapper = mountDialog()
    await flushPromises()
    const state: any = wrapper.vm.$.setupState

    expect(api.copyEngineering).toHaveBeenCalledWith(9)
    expect(state.mother.filmId).toBeNull()
    expect(state.motherStyles).toHaveLength(2)
    state.children[0].styleIds = [11]
    expect(state.canSubmit).toBe(true)

    await state.submit()
    await flushPromises()
    expect(api.splitPhysical).toHaveBeenCalledTimes(1)
    const [copyId, payload] = api.splitPhysical.mock.calls[0]
    expect(copyId).toBe(9)
    expect(payload.expectedRevision).toBe(3)
    expect(payload.operationId).toBeTruthy()
    expect(payload.children[0].styleIds).toEqual([11])
    expect(payload.children[0].designImage).toBeUndefined()
    expect(payload.children[0].designSource).toBeUndefined()
    wrapper.unmount()
  })

  it('跨产品色版拆片先确认再提交，不阻断', async () => {
    const wrapper = mountDialog()
    await flushPromises()
    const state: any = wrapper.vm.$.setupState
    state.children[0].styleIds = [11, 21]

    await state.submit()
    await flushPromises()

    expect(confirm).toHaveBeenCalledTimes(1)
    expect(confirm.mock.calls[0][0]).toContain('2 个产品')
    expect(api.splitPhysical).toHaveBeenCalledTimes(1)
    expect(api.splitPhysical.mock.calls[0][1].children[0].styleIds).toEqual([11, 21])
    wrapper.unmount()
  })

  it('同一色版分配给两个子片时就地拦截，不发拆片请求', async () => {
    const wrapper = mountDialog()
    await flushPromises()
    const state: any = wrapper.vm.$.setupState
    state.children[0].styleIds = [11]
    state.children.push({ styleIds: [11], image: '', designSource: '', sourceType: 'NONE' })

    expect(state.duplicateStyles).toEqual([11])
    expect(state.canSubmit).toBe(false)
    await state.submit()
    await flushPromises()
    expect(api.splitPhysical).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('母图裁剪结果带母图附件ID与裁剪区域，作为子片图提交', async () => {
    const wrapper = mountDialog()
    await flushPromises()
    const state: any = wrapper.vm.$.setupState
    state.children[0].styleIds = [11]
    state.onCropConfirm({
      rowKey: 0,
      source: '/api/system/attachment/download/501',
      image: 'data:image/png;base64,AAAA',
      rect: { x: 10, y: 20, width: 120, height: 80 },
    })
    await state.submit()
    await flushPromises()

    const payload = api.splitPhysical.mock.calls[0][1]
    expect(payload.children[0].designImage).toBe('data:image/png;base64,AAAA')
    const source = JSON.parse(payload.children[0].designSource)
    expect(source).toMatchObject({
      source: 'CROP', motherCopyId: 9, motherFileId: 501, x: 10, y: 20, width: 120, height: 80,
    })
    wrapper.unmount()
  })
})
