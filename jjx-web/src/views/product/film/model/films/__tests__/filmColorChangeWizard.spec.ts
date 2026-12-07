import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import FilmColorChangeWizard from '../components/FilmColorChangeWizard.vue'

const api = vi.hoisted(() => ({
  filmDetail: vi.fn(),
  createStyle: vi.fn(),
  updateStyle: vi.fn(),
  styleDetail: vi.fn(),
  activateStyle: vi.fn(),
  disableImpact: vi.fn(),
  applyDisableImpact: vi.fn(),
}))
const versionApi = vi.hoisted(() => ({
  versions: vi.fn(),
  detail: vi.fn(),
  createDraft: vi.fn(),
  publish: vi.fn(),
}))
const upload = vi.hoisted(() => vi.fn())
const messages = vi.hoisted(() => ({ success: vi.fn(), warning: vi.fn(), error: vi.fn(), info: vi.fn() }))
const box = vi.hoisted(() => ({ confirm: vi.fn(), alert: vi.fn() }))

vi.mock('@/api/product/film', () => ({ filmModelApi: api, filmVersionApi: versionApi }))
vi.mock('@/api/system/attachment', () => ({ attachmentApi: { upload } }))
vi.mock('element-plus', async (original) => ({
  ...(await original<typeof import('element-plus')>()),
  ElMessage: messages,
  ElMessageBox: box,
}))

const global = {
  directives: { loading: {} },
  stubs: {
    ElDialog: {
      props: ['modelValue'],
      template: '<div v-if="modelValue"><slot /><slot name="footer" /></div>',
    },
  },
}

const styleOne = {
  styleId: 1,
  styleNo: 'ST-2612-0001',
  name: '反印黑色',
  colorNo: 'K1',
  inkNo: 'INK-1',
  inkMaterialId: 7,
  printSide: '正印',
  finish: '哑光',
  mesh: 300,
  productId: 1,
  productCode: 'P001',
  productName: '面板A',
  status: 'ACTIVE',
}
const styleTwo = { ...styleOne, styleId: 2, styleNo: 'ST-2612-0002', name: '反印覆黑', colorNo: 'K2' }
const styleThree = { ...styleOne, styleId: 3, styleNo: 'ST-2612-0003', name: '反印红色', colorNo: 'K3' }
const film = { filmId: 1, filmNo: 'PF-2612-001', name: '面板A菲林', kind: 'LEAF', status: 'ACTIVE', styleCount: 3 }
const filmDetail = { data: { ...film, styles: [styleOne, styleTwo, styleThree] } }
const master = { masterId: 11, productId: 1, revision: 5 }
const published = { versionId: 101, versionNo: 1, status: 'PUBLISHED', revision: 2 }
const versionsResponse = { data: { master, records: [published], total: 1 } }
const publishedContent = {
  data: {
    master,
    version: published,
    content: {
      sourceFilm: { filmId: 1, filmNo: 'PF-2612-001' },
      styles: [styleOne, styleTwo, styleThree].map((row) => ({
        styleId: row.styleId,
        styleNo: row.styleNo,
        name: row.name,
        colorNo: row.colorNo,
      })),
    },
  },
}
const impactPreview = {
  data: {
    style: { styleId: 1, styleNo: 'ST-2612-0001', status: 'ACTIVE', revision: 3 },
    groups: [
      {
        type: 'FILM',
        label: '档案',
        items: [{ id: 1, no: 'PF-2612-001', editable: true, allowedActions: ['KEEP', 'REBIND'], recommended: 'KEEP' }],
      },
      {
        type: 'FILM_COPY',
        label: '实体片',
        items: [{ id: 31, no: 'FC-2612-001', editable: false, allowedActions: ['KEEP'], recommended: 'KEEP' }],
      },
      { type: 'SCREEN_PLATE', label: '网版', items: [] },
      {
        type: 'ROUTING_ITEM',
        label: '工艺路线',
        items: [{ id: 41, no: 'RT-1（草稿）', editable: true, allowedActions: ['KEEP', 'REBIND'], recommended: 'KEEP' }],
      },
    ],
  },
}

function businessError(message: string, code: number) {
  return Object.assign(new Error(message), { bizCode: code })
}

function mountWizard() {
  return mount(FilmColorChangeWizard, { props: { modelValue: true, film }, global })
}

async function selectAndPreview(wrapper: any) {
  const state = (wrapper.vm as any).$.setupState
  await state.selectOld(styleOne)
  state.goStepOne()
  state.newForm.name = '反印浅黑'
  state.newForm.colorNo = 'K9'
  state.newForm.image = { file: new File(['new-image'], 'new.png', { type: 'image/png' }), preview: 'blob:new' }
  await state.goPreview()
  await flushPromises()
  return state
}

beforeEach(() => {
  vi.clearAllMocks()
  api.filmDetail.mockResolvedValue(filmDetail)
  api.createStyle.mockResolvedValue({
    data: { styleId: 10, styleNo: 'ST-2612-0004', name: '反印浅黑', colorNo: 'K9', status: 'DRAFT', revision: 0, productId: 1 },
  })
  api.updateStyle.mockResolvedValue({ data: { styleId: 10, status: 'DRAFT', revision: 1, imageFileId: 555 } })
  api.activateStyle.mockResolvedValue({ data: { styleId: 10, status: 'ACTIVE', revision: 2 } })
  api.disableImpact.mockResolvedValue(impactPreview)
  api.applyDisableImpact.mockResolvedValue({ data: { styleId: 1, styleNo: 'ST-2612-0001', status: 'DISABLED', items: [] } })
  api.styleDetail.mockImplementation((styleId: number) => {
    if (styleId === 10) {
      return Promise.resolve({ data: { styleId: 10, styleNo: 'ST-2612-0004', name: '反印浅黑', colorNo: 'K9', status: 'DRAFT', revision: 1, imageFileId: 555, productId: 1 } })
    }
    const row = [styleOne, styleTwo, styleThree].find((style) => style.styleId === styleId) || styleOne
    return Promise.resolve({ data: { ...row, revision: 1 } })
  })
  upload.mockResolvedValue({ data: 555 })
  versionApi.versions.mockResolvedValue(versionsResponse)
  versionApi.detail.mockImplementation((_productId: number, versionId: number) => {
    if (versionId === 101) return Promise.resolve(publishedContent)
    return Promise.resolve({ data: { version: { versionId: 102, versionNo: 2, status: 'DRAFT', revision: 0 } } })
  })
  versionApi.createDraft.mockResolvedValue({ data: { versionId: 102, versionNo: 2, status: 'DRAFT', revision: 0 } })
  versionApi.publish.mockResolvedValue({ data: { versionId: 102, versionNo: 2, status: 'PUBLISHED', revision: 1 } })
  box.confirm.mockResolvedValue('confirm')
})

describe('菲林样式改色向导', () => {
  it('正常改色：按「建新样式→传图→启用→建草稿→发布→停旧」顺序执行，版本样式集合被替换', async () => {
    const wrapper = mountWizard()
    await flushPromises()
    const state = await selectAndPreview(wrapper)

    expect(state.preview.nextVersionNo).toBe(2)
    expect(state.preview.styleCount).toBe(3)
    expect(wrapper.text()).toContain('V2（含 3 个样式）')

    await state.execute()
    await flushPromises()

    expect(state.success).toBe(true)
    expect(state.step).toBe(3)
    expect(state.failure).toBe('')
    expect(api.createStyle).toHaveBeenCalledWith(
      expect.objectContaining({ name: '反印浅黑', colorNo: 'K9', productId: 1, filmIds: [1] }),
    )
    // 新样式不能复用旧样式图片：创建请求不带 imageFileId。
    expect(api.createStyle.mock.calls[0][0].imageFileId).toBeUndefined()
    expect(upload).toHaveBeenCalledWith(expect.any(File), 'film-style', 10)
    expect(api.updateStyle).toHaveBeenCalledWith(
      10,
      expect.objectContaining({ imageFileId: 555, expectedRevision: 0 }),
    )
    expect(api.updateStyle.mock.calls[0][1].filmIds).toBeUndefined()
    expect(api.activateStyle).toHaveBeenCalledWith(10, {
      expectedRevision: 1,
      reason: expect.stringContaining('改色'),
    })
    expect(versionApi.createDraft).toHaveBeenCalledWith(1, {
      sourceFilmId: 1,
      styleIds: [2, 3, 10],
      expectedRevision: 5,
    })
    expect(versionApi.publish).toHaveBeenCalledWith(1, 102, { expectedRevision: 0 })
    expect(api.applyDisableImpact).toHaveBeenCalledWith(
      1,
      expect.objectContaining({
        expectedRevision: 3,
        items: [
          { type: 'FILM', id: 1, action: 'KEEP' },
          { type: 'ROUTING_ITEM', id: 41, action: 'KEEP' },
        ],
      }),
    )

    const order = [
      api.createStyle.mock.invocationCallOrder[0],
      upload.mock.invocationCallOrder[0],
      api.updateStyle.mock.invocationCallOrder[0],
      api.activateStyle.mock.invocationCallOrder[0],
      versionApi.createDraft.mock.invocationCallOrder[0],
      versionApi.publish.mock.invocationCallOrder[0],
      api.applyDisableImpact.mock.invocationCallOrder[0],
    ]
    expect([...order].sort((left, right) => left - right)).toEqual(order)
    expect(wrapper.text()).toContain('路线需重新提交才会冻结新版本；已出片的实体片和网版历史不受影响')
    wrapper.unmount()
  })

  it('没有上传新样式图片时拦截在第二步，不创建任何样式', async () => {
    const wrapper = mountWizard()
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    await state.selectOld(styleOne)
    state.goStepOne()
    state.newForm.name = '反印浅黑'
    state.newForm.colorNo = 'K9'
    await state.goPreview()

    expect(state.step).toBe(1)
    expect(state.formError).toContain('图片')
    expect(api.createStyle).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('旧样式已出片/有网版引用时，在选样式后明确提示历史不受影响', async () => {
    const wrapper = mountWizard()
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    await state.selectOld(styleOne)
    await flushPromises()

    expect(state.impactHint).toContain('1 张实体片')
    expect(state.impactHint).toContain('网版历史保留')
    expect(wrapper.text()).toContain('已出片与网版历史保留')
    wrapper.unmount()
  })

  it('发布失败时立即停手：旧样式仍 ACTIVE，已建草稿可重试且不重复建样式', async () => {
    versionApi.publish.mockRejectedValueOnce(businessError('菲林版本已变化，请刷新后重试', 409))
    const wrapper = mountWizard()
    await flushPromises()
    const state = await selectAndPreview(wrapper)

    await state.execute()
    await flushPromises()

    expect(state.success).toBe(false)
    expect(state.failure).toContain('第 5 步')
    expect(state.failure).toContain('旧样式 ST-2612-0001 仍保持启用')
    expect(state.stepStates[4]).toBe('failed')
    expect(state.stepStates[5]).toBe('')
    expect(api.applyDisableImpact).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('新样式 ST-2612-0004 已启用，版本尚未发布')

    await state.execute()
    await flushPromises()

    expect(state.success).toBe(true)
    expect(api.createStyle).toHaveBeenCalledTimes(1)
    expect(api.applyDisableImpact).toHaveBeenCalledTimes(1)
    expect(wrapper.text()).toContain('改色完成')
    wrapper.unmount()
  })

  it('当前没有已发布版本时阻断，不创建样式、不发布版本', async () => {
    versionApi.versions.mockResolvedValue({ data: { master, records: [], total: 0 } })
    const wrapper = mountWizard()
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState

    expect(state.step).toBe(0)
    expect(state.blocking).toContain('没有已发布菲林版本')
    expect(wrapper.text()).toContain('没有已发布菲林版本')

    await state.selectOld(styleOne)
    state.goStepOne()
    expect(state.step).toBe(0)
    expect(api.createStyle).not.toHaveBeenCalled()
    expect(versionApi.publish).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('存在未处理草稿时阻断，提示先处理草稿而不是猜一个基线', async () => {
    versionApi.versions.mockResolvedValue({
      data: { master, records: [{ versionId: 103, versionNo: 2, status: 'DRAFT', revision: 0 }, published], total: 2 },
    })
    const wrapper = mountWizard()
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState

    expect(state.blocking).toContain('未处理草稿 V2')
    expect(wrapper.text()).toContain('未处理草稿 V2')
    expect(api.createStyle).not.toHaveBeenCalled()
    wrapper.unmount()
  })
})
