import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import FilmImpositionMaintenanceDialog from '../components/FilmImpositionMaintenanceDialog.vue'

const api = vi.hoisted(() => ({
  impositions: vi.fn(),
  impositionDetail: vi.fn(),
  bindImpositionDesign: vi.fn(),
  routeFilmStyles: vi.fn(),
  createImposition: vi.fn(),
  updateImposition: vi.fn(),
  changeImpositionStatus: vi.fn(),
  upload: vi.fn(),
}))

vi.mock('@/api/product/film', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/product/film')>()
  return { ...actual, filmModelApi: { ...actual.filmModelApi, ...api } }
})

vi.mock('@/api/system/attachment', () => ({
  attachmentApi: {
    downloadUrl: (id: number) => `/api/system/attachment/download/${id}`,
    upload: api.upload,
  },
}))

const global = {
  stubs: {
    AppDialog: { props: ['modelValue', 'title'], template: '<section v-if="modelValue"><slot /><slot name="footer" /></section>' },
  },
}

const row = {
  impositionId: 7,
  impositionNo: 'IM-2612-0001',
  name: '双产品拼版',
  status: 'ACTIVE',
  revision: 2,
  lineCount: 2,
  productCount: 1,
  designFileId: null,
  designStatus: 'NONE',
}

const lines = [
  { lineId: 1, styleId: 11, styleNo: 'ST-11', name: '覆黑', colorNo: 'PANTONE-1', versionNo: 2, filmVersionId: 31, x: 0, y: 0, rotation: 0, sortNo: 1, productId: 1, productCode: 'YL-001-MEOO', productName: '抽屉盒' },
]

const createdDetail = { ...row, impositionId: 8, impositionNo: 'IM-2612-0002', revision: 0, designFileId: null, designStatus: 'NONE', lines }
const boundDetail = { ...createdDetail, designFileId: 501, designStatus: 'OK', designName: '拼版图.png', designWidth: 1200, designHeight: 800 }

function lineDraft() {
  return {
    styleId: 11, filmVersionId: 31, versionNo: 2, styleNo: 'ST-11', name: '覆黑', colorNo: 'PANTONE-1',
    productId: 1, productLabel: 'YL-001-MEOO 抽屉盒', x: 0, y: 0, rotation: 0,
  }
}

function mountDialog() {
  return mount(FilmImpositionMaintenanceDialog, {
    props: { modelValue: true, products: [{ productId: 1, productCode: 'YL-001-MEOO', productName: '抽屉盒' }] },
    global,
  })
}

beforeEach(() => {
  api.impositions.mockReset().mockResolvedValue({ data: { records: [row], total: 1 } })
  api.impositionDetail.mockReset().mockResolvedValue({ data: { ...row, lines } })
  api.bindImpositionDesign.mockReset().mockResolvedValue({ data: boundDetail })
  api.routeFilmStyles.mockReset().mockResolvedValue({ data: { records: [] } })
  api.createImposition.mockReset().mockResolvedValue({ data: createdDetail })
  api.updateImposition.mockReset().mockResolvedValue({ data: { ...row, designFileId: 501, designStatus: 'STALE', lines } })
  api.changeImpositionStatus.mockReset()
  api.upload.mockReset().mockResolvedValue({ data: 501 })
})

describe('拼版维护：选图后保存自动绑定', () => {
  it('新建拼版选图后一次保存：建拼版 → 上传 → 绑定', async () => {
    const wrapper = mountDialog()
    await flushPromises()
    const state: any = wrapper.vm.$.setupState
    state.startCreate()
    state.lines.push(lineDraft())
    await flushPromises()
    expect(wrapper.text()).toContain('选图并保存')
    const file = new File(['png'], '拼版图.png', { type: 'image/png' })
    state.onDesignSelected(file)
    state.designPreview = 'data:image/png;base64,AAAA'
    expect(state.hasDesign).toBe(true)

    await state.save()
    await flushPromises()

    expect(api.createImposition).toHaveBeenCalledTimes(1)
    expect(api.upload).toHaveBeenCalledWith(file, 'film_imposition', 8)
    expect(api.bindImpositionDesign).toHaveBeenCalledWith(8, {
      attachmentId: 501,
      expectedRevision: 0,
      reason: undefined,
    })
    expect(state.designFile).toBeNull()
    expect(state.editing.designStatus).toBe('OK')
    expect(state.previewUrl).toContain('/system/attachment/download/501')
    wrapper.unmount()
  })

  it('绑定失败保留已选图与提示，重试绑定不重选/不重复上传', async () => {
    api.bindImpositionDesign.mockRejectedValueOnce(new Error('网络中断'))
    const wrapper = mountDialog()
    await flushPromises()
    const state: any = wrapper.vm.$.setupState
    state.startCreate()
    state.lines.push(lineDraft())
    const file = new File(['png'], '拼版图.png', { type: 'image/png' })
    state.onDesignSelected(file)
    state.designPreview = 'data:image/png;base64,AAAA'

    await state.save()
    await flushPromises()
    expect(state.designFile).toBe(file)
    expect(state.pendingBind).toBeTruthy()
    expect(state.bindError).toContain('拼版已保存，但拼版图未绑定')
    expect(api.upload).toHaveBeenCalledTimes(1)

    await state.retryBind()
    await flushPromises()
    expect(api.bindImpositionDesign).toHaveBeenCalledTimes(2)
    expect(api.upload).toHaveBeenCalledTimes(1)
    expect(state.designFile).toBeNull()
    expect(state.pendingBind).toBeNull()
    expect(state.bindError).toBe('')
    wrapper.unmount()
  })

  it('编辑已有拼版选新图必须填原因，保存后自动绑定', async () => {
    const wrapper = mountDialog()
    await flushPromises()
    const state: any = wrapper.vm.$.setupState
    api.impositionDetail.mockResolvedValueOnce({
      data: { ...row, designFileId: 501, designStatus: 'OK', lines },
    })
    await state.edit({ ...row, designFileId: 501, designStatus: 'OK' })
    await flushPromises()
    const file = new File(['png'], '新拼版图.png', { type: 'image/png' })
    state.onDesignSelected(file)
    state.designPreview = 'data:image/png;base64,BBBB'

    state.designReason = ''
    await state.save()
    await flushPromises()
    expect(api.updateImposition).not.toHaveBeenCalled()

    state.designReason = '客户改版'
    await state.save()
    await flushPromises()
    expect(api.updateImposition).toHaveBeenCalledTimes(1)
    expect(api.upload).toHaveBeenCalledWith(file, 'film_imposition', 7)
    expect(api.bindImpositionDesign).toHaveBeenCalledWith(7, {
      attachmentId: 501,
      expectedRevision: 2,
      reason: '客户改版',
    })
    wrapper.unmount()
  })

  it('未选图保存仍可保存无图拼版，状态保持无图', async () => {
    const wrapper = mountDialog()
    await flushPromises()
    const state: any = wrapper.vm.$.setupState
    state.startCreate()
    state.lines.push(lineDraft())

    await state.save()
    await flushPromises()

    expect(api.createImposition).toHaveBeenCalledTimes(1)
    expect(api.upload).not.toHaveBeenCalled()
    expect(api.bindImpositionDesign).not.toHaveBeenCalled()
    expect(state.editing.designStatus).toBe('NONE')
    wrapper.unmount()
  })
})
