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
}))

vi.mock('@/api/product/film', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/product/film')>()
  return { ...actual, filmModelApi: { ...actual.filmModelApi, ...api } }
})

vi.mock('@/api/system/attachment', () => ({
  attachmentApi: { downloadUrl: (id: number) => `/api/system/attachment/download/${id}` },
}))

const UploaderStub = {
  name: 'AttachmentUploader',
  props: ['bizType', 'bizId', 'accept', 'multiple', 'buttonText'],
  emits: ['success'],
  template: '<button class="uploader-stub">upload</button>',
}

const global = {
  stubs: {
    AppDialog: { props: ['modelValue', 'title'], template: '<section v-if="modelValue"><slot /><slot name="footer" /></section>' },
    AttachmentUploader: UploaderStub,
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

beforeEach(() => {
  api.impositions.mockReset().mockResolvedValue({ data: { records: [row], total: 1 } })
  api.impositionDetail.mockReset().mockResolvedValue({ data: { ...row, lines } })
  api.bindImpositionDesign.mockReset().mockResolvedValue({
    data: { ...row, designFileId: 501, designStatus: 'OK', designName: '拼版图.png', designWidth: 1200, designHeight: 800, lines },
  })
  api.routeFilmStyles.mockReset().mockResolvedValue({ data: { records: [] } })
  api.createImposition.mockReset()
  api.updateImposition.mockReset()
  api.changeImpositionStatus.mockReset()
})

describe('拼版维护：拼版图上传校验与绑定', () => {
  it('只向附件上传组件放行 PNG/JPG/TIFF，并绑定到当前拼版', async () => {
    const wrapper = mount(FilmImpositionMaintenanceDialog, {
      props: { modelValue: true, products: [{ productId: 1, productCode: 'YL-001-MEOO', productName: '抽屉盒' }] },
      global,
    })
    await flushPromises()
    const state: any = wrapper.vm.$.setupState
    await state.edit(row)
    await flushPromises()

    const uploader = wrapper.findComponent({ name: 'AttachmentUploader' })
    expect(uploader.exists()).toBe(true)
    expect(uploader.props('bizType')).toBe('film_imposition')
    expect(uploader.props('bizId')).toBe(7)
    expect(uploader.props('accept')).toEqual(['.png', '.jpg', '.jpeg', '.tiff', '.tif'])
    expect(uploader.props('accept')).not.toContain('.pdf')

    uploader.vm.$emit('success', 501)
    await flushPromises()

    expect(api.bindImpositionDesign).toHaveBeenCalledWith(7, {
      attachmentId: 501,
      expectedRevision: 2,
      reason: undefined,
    })
    expect(state.editing.designStatus).toBe('OK')
    expect(state.previewUrl).toContain('/system/attachment/download/501')
    wrapper.unmount()
  })

  it('拼版图未上传时保存提示先上传，状态保持无图', async () => {
    api.createImposition.mockResolvedValue({
      data: { ...row, impositionId: 8, impositionNo: 'IM-2612-0002', designFileId: null, designStatus: 'NONE', lines },
    })
    const wrapper = mount(FilmImpositionMaintenanceDialog, {
      props: { modelValue: true, products: [{ productId: 1, productCode: 'YL-001-MEOO', productName: '抽屉盒' }] },
      global,
    })
    await flushPromises()
    const state: any = wrapper.vm.$.setupState
    state.startCreate()
    state.lines.push({
      styleId: 11,
      filmVersionId: 31,
      versionNo: 2,
      styleNo: 'ST-11',
      name: '覆黑',
      colorNo: 'PANTONE-1',
      productId: 1,
      productLabel: 'YL-001-MEOO 抽屉盒',
      x: 0,
      y: 0,
      rotation: 0,
    })
    await state.save()
    await flushPromises()

    expect(api.createImposition).toHaveBeenCalledTimes(1)
    expect(state.editing.designStatus).toBe('NONE')
    wrapper.unmount()
  })
})
