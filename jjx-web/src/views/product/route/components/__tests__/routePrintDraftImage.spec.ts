/**
 * 卡 dev-20261222-004：工艺路线印刷行附件支持未保存路线前上传。
 *
 * 覆盖：
 * 1）手工行没有 styleId 时附件入口直接进入临时图片上传，不再提示先保存路线；
 * 2）上传成功后图片随当前行保存（ROUTE_DRAFT + imageFileId + draftKey），保存前行内可见待保存状态，
 *    手工行仍保持可编辑；
 * 3）替换/清空图片、删除行、放弃整条路线时清理旧临时草稿引用；
 * 4）已保存的 ROUTE_DRAFT 样式仍走原样式详情 + 编辑入口，不改变锁定规则。
 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia } from 'pinia'
import { mount, flushPromises } from '@vue/test-utils'
import { nextTick, defineComponent } from 'vue'
import RouteItemIconEditor from '../RouteItemIconEditor.vue'
import { ElMessageBox } from 'element-plus'

const msgs = vi.hoisted(() => ({ success: vi.fn(), warning: vi.fn(), error: vi.fn() }))
const attachmentRefs = vi.hoisted(() => ({
  drafts: vi.fn(),
  removeDraft: vi.fn(),
}))
const styleDialog = vi.hoisted(() => ({
  openDraftImage: vi.fn(),
  openEdit: vi.fn(),
}))
const filmApi = vi.hoisted(() => ({
  styleDetail: vi.fn(),
  styleLibrary: vi.fn(),
  routeFilmStyles: vi.fn(),
}))
vi.mock('element-plus', async (importOriginal) => ({
  ...(await importOriginal<typeof import('element-plus')>()),
  ElMessage: msgs,
  ElMessageBox: { confirm: vi.fn() },
}))
vi.mock('@/api/system/attachmentRef', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/system/attachmentRef')>()
  return { ...actual, attachmentRefApi: { ...actual.attachmentRefApi, ...attachmentRefs } }
})
vi.mock('@/api/product/film', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/product/film')>()
  return { ...actual, filmModelApi: { ...actual.filmModelApi, ...filmApi } }
})
vi.mock('@/api/engineering/colorSample', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/engineering/colorSample')>()
  return {
    ...actual,
    colorSampleApi: { list: vi.fn().mockResolvedValue({ data: [] }) },
  }
})
vi.mock('@/api/engineering/inkBatch', () => ({
  inkBatchApi: { list: vi.fn(async () => ({ data: { records: [], total: 0 } })) },
}))
vi.mock('@/api/inventory/material', () => ({
  materialApi: { search: vi.fn().mockResolvedValue({ data: { records: [] } }) },
}))
vi.mock('sortablejs', () => ({ default: { create: vi.fn(() => ({ destroy() {} })) } }))

const StyleDialogStub = defineComponent({
  name: 'StyleFormDialog',
  props: ['imageOnly'],
  setup(_, { expose }) {
    expose({
      openDraftImage: styleDialog.openDraftImage,
      openEdit: styleDialog.openEdit,
    })
    return () => null
  },
})
const GLOBAL = {
  stubs: {
    SvgIcon: true,
    RouteRemarkAutocomplete: true,
    EngineeringRoutingItem: true,
    ProcessOperation: true,
    FilmStylePreview: true,
    PrintPlateDetails: true,
    FilmStylePickerDialog: true,
    StyleFormDialog: StyleDialogStub,
  },
}

let wrapper: ReturnType<typeof mount> | null = null
beforeEach(() => {
  vi.clearAllMocks()
  attachmentRefs.drafts.mockResolvedValue({ data: [] })
  attachmentRefs.removeDraft.mockResolvedValue({ data: null })
  filmApi.styleDetail.mockResolvedValue({ data: { status: 'DRAFT', styleId: 21, imageFileId: 90 } })
})
afterEach(() => {
  wrapper?.unmount()
  wrapper = null
})

function mountEditor() {
  wrapper = mount(RouteItemIconEditor, {
    props: { modelValue: [], standardProcesses: [], productId: 1 },
    global: { ...GLOBAL, plugins: [createPinia()] },
  })
  return wrapper
}
function stateOf(w: ReturnType<typeof mount>): any {
  return (w.vm as any).$.setupState
}
async function addManualRow(w: ReturnType<typeof mount>) {
  const state = stateOf(w)
  state.addPrintRow()
  await nextTick()
  await flushPromises()
  state.printRows[0].processName = '手工印序'
  return state.printRows[0]
}
async function clickAttachment(w: ReturnType<typeof mount>) {
  const button = w.findAll('.print-area button').find((item) => item.text() === '附件')
  expect(button).toBeTruthy()
  await button!.trigger('click')
  await flushPromises()
  await nextTick()
}

describe('工艺路线印刷行未保存先上传图片（dev-20261222-004）', () => {
  it('未保存手工行点附件直接上传临时图片，不要求先保存路线', async () => {
    const w = mountEditor()
    const row = await addManualRow(w)
    await clickAttachment(w)
    expect(styleDialog.openDraftImage).toHaveBeenCalledWith(
      expect.objectContaining({ productId: 1 })
    )
    const args = styleDialog.openDraftImage.mock.calls[0][0]
    expect(args.draftKey).toMatch(/^rp-[A-Za-z0-9-]{16,}$/)
    expect(args.imageFileId).toBeUndefined()
    expect(msgs.warning).not.toHaveBeenCalledWith(expect.stringContaining('请先保存工艺路线'))
    expect(row.filmStyleJson ?? null).toBeNull()
  })

  it('上传结果保存在当前行，保存前显示待保存状态且手工行仍可编辑', async () => {
    const w = mountEditor()
    const row = await addManualRow(w)
    await clickAttachment(w)
    const { draftKey } = styleDialog.openDraftImage.mock.calls[0][0]
    stateOf(w).onStyleAttachmentSaved({ draft: true, draftKey, imageFileId: 91 })
    await nextTick()
    await flushPromises()
    const snapshot = JSON.parse(row.filmStyleJson)
    expect(snapshot).toMatchObject({
      model: 'ROUTE_DRAFT',
      styles: [{ styleId: 0, imageFileId: 91, draftKey }],
    })
    expect(w.text()).toContain('图片待保存')
    expect(w.find('input[placeholder="如：丝印/移印/网印"]').exists()).toBe(true)
    expect(JSON.parse((w.vm as any).getItems()[0].filmStyleJson).styles[0].imageFileId).toBe(91)
  })

  it('替换图片时移除旧临时草稿引用，保留新图片', async () => {
    const w = mountEditor()
    const row = await addManualRow(w)
    await clickAttachment(w)
    const { draftKey } = styleDialog.openDraftImage.mock.calls[0][0]
    stateOf(w).onStyleAttachmentSaved({ draft: true, draftKey, imageFileId: 91 })
    await flushPromises()
    attachmentRefs.drafts.mockResolvedValue({ data: [{ id: 5, attachmentId: 91 }] })
    await clickAttachment(w)
    expect(styleDialog.openDraftImage).toHaveBeenLastCalledWith(
      expect.objectContaining({ draftKey, imageFileId: 91 })
    )
    stateOf(w).onStyleAttachmentSaved({ draft: true, draftKey, imageFileId: 92 })
    await flushPromises()
    expect(attachmentRefs.drafts).toHaveBeenCalledWith(draftKey)
    expect(attachmentRefs.removeDraft).toHaveBeenCalledWith(5)
    expect(JSON.parse(row.filmStyleJson).styles[0].imageFileId).toBe(92)
  })

  it('清空图片时移除临时草稿引用并清除行内待保存状态', async () => {
    const w = mountEditor()
    const row = await addManualRow(w)
    await clickAttachment(w)
    const { draftKey } = styleDialog.openDraftImage.mock.calls[0][0]
    stateOf(w).onStyleAttachmentSaved({ draft: true, draftKey, imageFileId: 91 })
    await flushPromises()
    attachmentRefs.drafts.mockResolvedValue({ data: [{ id: 6, attachmentId: 91 }] })
    await clickAttachment(w)
    stateOf(w).onStyleAttachmentSaved({
      draft: true,
      draftKey,
      imageFileId: null,
      clearImage: true,
    })
    await flushPromises()
    expect(attachmentRefs.removeDraft).toHaveBeenCalledWith(6)
    expect(JSON.parse(row.filmStyleJson).styles[0].imageFileId).toBeUndefined()
    expect(w.text()).not.toContain('图片待保存')
  })

  it('删除未保存行时清理其临时草稿引用', async () => {
    vi.mocked(ElMessageBox.confirm).mockResolvedValue('confirm' as any)
    const w = mountEditor()
    const row = await addManualRow(w)
    await clickAttachment(w)
    const { draftKey } = styleDialog.openDraftImage.mock.calls[0][0]
    stateOf(w).onStyleAttachmentSaved({ draft: true, draftKey, imageFileId: 91 })
    await flushPromises()
    attachmentRefs.drafts.mockResolvedValue({ data: [{ id: 7, attachmentId: 91 }] })
    await stateOf(w).removePrintRow(row)
    await flushPromises()
    expect(attachmentRefs.removeDraft).toHaveBeenCalledWith(7)
    expect(stateOf(w).printRows).toHaveLength(0)
  })

  it('放弃整条路线时清理所有待保存图片草稿', async () => {
    const w = mountEditor()
    const row = await addManualRow(w)
    await clickAttachment(w)
    const { draftKey } = styleDialog.openDraftImage.mock.calls[0][0]
    stateOf(w).onStyleAttachmentSaved({ draft: true, draftKey, imageFileId: 91 })
    await flushPromises()
    attachmentRefs.drafts.mockResolvedValue({ data: [{ id: 8, attachmentId: 91 }] })
    await (w.vm as any).discardPendingImages()
    expect(attachmentRefs.removeDraft).toHaveBeenCalledWith(8)
    expect(JSON.parse(row.filmStyleJson).styles[0].imageFileId).toBe(91)
  })

  it('已保存的色版草稿仍走样式详情与编辑入口，不进入临时上传', async () => {
    const w = mountEditor()
    const row = await addManualRow(w)
    row.filmStyleJson = JSON.stringify({
      model: 'ROUTE_DRAFT',
      styles: [{ styleId: 21, styleNo: 'ST21', revision: 1, imageFileId: 90 }],
    })
    filmApi.styleDetail.mockClear()
    styleDialog.openEdit.mockClear()
    await clickAttachment(w)
    expect(filmApi.styleDetail).toHaveBeenCalledWith(21)
    expect(styleDialog.openEdit).toHaveBeenCalledWith({ styleId: 21 })
    expect(styleDialog.openDraftImage).not.toHaveBeenCalled()
  })
})
