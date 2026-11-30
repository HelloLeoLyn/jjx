import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import FilmManagement from '../components/FilmManagement.vue'
import FilmBasicFields from '../components/FilmBasicFields.vue'
import FilmVersionFields from '../components/FilmVersionFields.vue'
import FilmVersionPanel from '../components/FilmVersionPanel.vue'
import AttachmentCenter from '@/components/attachment/AttachmentCenter.vue'
import VersionStylesEditor from '@/components/printing/VersionStylesEditor.vue'
import { ArtworkVersionStatusEnum as Status } from '@/enums/product/film'
import type { ArtworkView } from '@/types/engineering/printingArtwork'
vi.mock('@/api/inventory/material', () => ({ materialApi: { search: vi.fn().mockResolvedValue({ data: { records: [] } }) } }))

const api = vi.hoisted(() => ({ list: vi.fn(), detail: vi.fn(), edit: vi.fn(), createWithInitialVersion: vi.fn(), createVersion: vi.fn(), editVersion: vi.fn() }))
const messages = vi.hoisted(() => ({ warning: vi.fn(), success: vi.fn(), error: vi.fn() }))
const confirm = vi.hoisted(() => vi.fn())
vi.mock('@/api/product/film', () => ({ printingArtworkApi: api }))
vi.mock('@/api/engineering/printingSearch', () => ({ printingSearchApi: { search: vi.fn() } }))
vi.mock('@/api/product', () => ({ listProductPage: vi.fn().mockResolvedValue({ data: { records: [] } }), searchProduct: vi.fn().mockResolvedValue({ data: [] }), getProductInfo: vi.fn().mockResolvedValue({ data: { productId: 10, productCode: 'P10', productName: '产品10' } }) }))
vi.mock('@/api/sales/sampleOrder', () => ({ sampleOrderApi: { page: vi.fn().mockResolvedValue({ data: { records: [] } }) } }))
vi.mock('vue-router', () => ({ useRouter: () => ({ push: vi.fn() }) }))
vi.mock('element-plus', async original => ({ ...await original<typeof import('element-plus')>(), ElMessage: messages, ElMessageBox: { confirm } }))
vi.mock('@/components/product/productFilePreviewUtils', () => ({ fileKind: () => 'other', renderFile: vi.fn(), downloadFile: vi.fn() }))
vi.mock('@/components/attachment/AttachmentCenter.vue', async () => {
  const { defineComponent, ref } = await import('vue')
  return { default: defineComponent({ name: 'AttachmentCenter', setup(_, { expose }) {
    const pending = ref<any[]>([]), uploading = ref(false)
    expose({ pending, uploading, getPendingEntries: () => pending.value, clearPending: () => { pending.value = [] } })
    return { pending, uploading }
  }, template: '<div class="test-upload">{{ pending.length }} 份待保存图纸</div>' }) }
})
const art = (): ArtworkView => ({ artworkId: 1, artworkNo: 'PW-001', name: '面板菲林', family: '面板', productIds: [10], revision: 3, defaultVersionId: 11, versions: [
  { versionId: 11, versionNo: 'V1', status: Status.RELEASED.value, revision: 4, drawingFileId: 91, drawingFileName: '正式图纸.pdf', technicalSpec: '正式技术要求', stylesJson: JSON.stringify([{ styleNo: 'A', name: '正面文字', inkColor: 'RED' }]) },
  { versionId: 12, versionNo: 'V2', status: Status.DRAFT.value, revision: 6, drawingFileId: 92, technicalSpec: '草稿技术要求', stylesJson: JSON.stringify([{ styleNo: 'A', name: '草稿文字', inkColor: 'BLUE' }]) },
], films: [] })
const wrappers: ReturnType<typeof mount>[] = []
const global = { directives: { hasPermi: () => {}, loading: () => {} }, stubs: { ElDialog: { props: ['modelValue'], template: '<aside v-if="modelValue"><slot/><slot name="footer"/></aside>' }, ElDrawer: { template: '<aside/>' } } }
function panel(data = art()) { const w = mount(FilmVersionPanel, { props: { artwork: data }, global }); wrappers.push(w); return w }
function uploader(w: ReturnType<typeof mount>) { return w.findComponent(AttachmentCenter).vm as any }
function state(w: ReturnType<typeof mount>) { return (w.vm as any).$.setupState }
beforeEach(() => {
  vi.clearAllMocks(); confirm.mockResolvedValue('confirm')
  api.list.mockResolvedValue({ data: { records: [{ ...art(), versionCount: 2, releasedVersionCount: 1 }], total: 1 } })
  api.detail.mockImplementation(async () => ({ data: art() }))
  api.edit.mockResolvedValue({ data: { artworkId: 1 } }); api.createWithInitialVersion.mockResolvedValue({ data: { artworkId: 2, versionId: 21 } })
  api.editVersion.mockResolvedValue({ data: { versionId: 12 } }); api.createVersion.mockResolvedValue({ data: { versionId: 13 } })
})
afterEach(() => wrappers.splice(0).forEach(w => w.unmount()))

describe('菲林新增编辑共用组件', () => {
  it('已有空白草稿版本进入编辑时补一条，发布版本只读查看不生成样式', async () => {
    const data = art(); data.versions!.forEach(version => { version.stylesJson = '[]' })
    const w = panel(data); await flushPromises()
    expect(state(w).styles).toEqual([])
    expect(w.findComponent(VersionStylesEditor).exists()).toBe(false)
    await state(w).selectVersion(12); await flushPromises()
    expect(state(w).styles).toEqual([{ name: '面板菲林', inkColor: '' }])
    expect(api.editVersion).not.toHaveBeenCalled()
    await state(w).save()
    expect(JSON.parse(api.editVersion.mock.calls[0][1].stylesJson)).toEqual([{ name: '面板菲林', inkColor: '' }])
  })
  it('新增菲林不进入样式页也会随菲林名称保存默认一条样式', async () => {
    const w = mount(FilmManagement, { global }); wrappers.push(w); await flushPromises()
    await state(w).openMaster(); await flushPromises()
    await w.find('input[aria-label="菲林名称"]').setValue('默认名称菲林')
    state(w).masterDraft.productIds = [10]
    await flushPromises(); await state(w).saveMaster()
    expect(JSON.parse(api.createWithInitialVersion.mock.calls[0][0].stylesJson)).toEqual([{ name: '默认名称菲林', inkColor: '' }])
  })
  it('编辑已有样式不重命名，新增空白版本保存菲林名称默认样式', async () => {
    const w = panel(); await flushPromises(); await state(w).selectVersion(12); await flushPromises()
    expect(state(w).styles[0].name).toBe('草稿文字')
    await state(w).createVersion(); await flushPromises()
    expect(state(w).styles).toEqual([{ name: '面板菲林', inkColor: '' }])
    await state(w).save()
    expect(JSON.parse(api.createVersion.mock.calls[0][1].stylesJson)).toEqual([{ name: '面板菲林', inkColor: '' }])
  })
  it('只读版本显示发布时的默认油墨，草稿保存完整油墨引用', async () => {
    const data = art()
    data.versions![0].stylesJson = JSON.stringify([{ styleNo: 'A', name: '正面文字', inkColor: 'RED', inkNo: '发布黑墨', inkMaterialId: 1982 }])
    const w = panel(data); await flushPromises()
    expect(w.text()).toContain('正面文字：发布黑墨')
    await state(w).selectVersion(12); await flushPromises()
    w.findComponent(VersionStylesEditor).vm.$emit('update:modelValue', [{ styleNo: 'A', name: '草稿文字', inkColor: 'BLUE', inkNo: '草稿蓝墨', inkMaterialId: 1985 }])
    await state(w).save()
    expect(JSON.parse(api.editVersion.mock.calls[0][1].stylesJson)[0]).toMatchObject({ inkNo: '草稿蓝墨', inkMaterialId: 1985 })
  })
  it('新增通过共用组件一次提交档案、图纸、技术要求及样式', async () => {
    const w = mount(FilmManagement, { global }); wrappers.push(w); await flushPromises()
    await state(w).openMaster(); await flushPromises()
    expect(w.findComponent(FilmBasicFields).exists()).toBe(true)
    expect(w.findComponent(FilmVersionFields).props('initial')).toBe(true)
    await w.find('input[aria-label="菲林名称"]').setValue('新增菲林')
    state(w).masterDraft.productIds = [10]
    state(w).masterTab = 'version'; await flushPromises()
    await w.find('textarea[aria-label="初始版本技术要求"]').setValue('新增技术要求')
    w.findComponent(VersionStylesEditor).vm.$emit('update:modelValue', [{ name: '正面', inkColor: 'RED' }])
    uploader(w).pending = [{ attachmentId: 99, documentType: 'FILM' }]; await flushPromises()
    expect(w.findComponent(AttachmentCenter).attributes('auto-bind')).toBe('false')
    expect(w.findComponent(AttachmentCenter).attributes('source-type')).toBe('print_artwork_version')
    expect(api.createWithInitialVersion).not.toHaveBeenCalled()
    await state(w).saveMaster()
    expect(api.createWithInitialVersion).toHaveBeenCalledWith(expect.objectContaining({ name: '新增菲林', productIds: [10], technicalSpec: '新增技术要求', drawingFileId: 99, drawingDocumentType: 'FILM', stylesJson: JSON.stringify([{ name: '正面', inkColor: 'RED' }]) }))
  })
  it('编辑同窗展示当前版本完整资料，已发布不提供可写表单', async () => {
    const w = mount(FilmManagement, { global }); wrappers.push(w); await flushPromises()
    await state(w).openMaster({ artworkId: 1 }); state(w).masterTab = 'version'; await flushPromises()
    const version = w.findComponent(FilmVersionFields)
    expect(version.props('readOnly')).toBe(true)
    for (const value of ['正式图纸.pdf', '正式技术要求', '正面文字', 'RED', '内容只读']) expect(w.text()).toContain(value)
    expect(version.findComponent(VersionStylesEditor).exists()).toBe(false)
    expect(version.findComponent(AttachmentCenter).exists()).toBe(false)
    expect(w.findAll('button').some(button => button.text() === '保存基本资料')).toBe(false)
    await state(w.findComponent(FilmVersionPanel)).selectVersion(12); await flushPromises()
    expect(w.findComponent(FilmVersionFields).props('readOnly')).toBe(false)
    expect(w.find('textarea[aria-label="版本技术要求"]').element).toHaveProperty('value', '草稿技术要求')
    expect(w.findAll('button').some(button => button.text() === '保存版本')).toBe(true)
  })
  it('同窗新增版本后刷新主档并发号，随后保存基本资料保留用户输入且不重复新建', async () => {
    let current = art()
    api.detail.mockImplementation(async () => ({ data: structuredClone(current) }))
    api.createVersion.mockImplementationOnce(async (_id, command) => {
      current = { ...current, revision: 4, versions: [...current.versions!, { versionId: 13, versionNo: command.versionNo, status: Status.DRAFT.value, revision: 0, drawingFileId: command.drawingFileId, stylesJson: command.stylesJson, technicalSpec: command.technicalSpec }] }
      return { data: { versionId: 13 } }
    })
    const w = mount(FilmManagement, { global }); wrappers.push(w); await flushPromises()
    await state(w).openMaster({ artworkId: 1 }); await flushPromises()
    await w.find('input[aria-label="菲林名称"]').setValue('未保存的新名称')
    state(w).masterTab = 'version'; await flushPromises()
    const version = w.findComponent(FilmVersionPanel)
    await state(version).createVersion(); await flushPromises()
    uploader(version).pending = [{ attachmentId: 103, documentType: 'FILM' }]
    await state(version).save(); await flushPromises()
    expect(state(w).masterDraft.revision).toBe(4)
    expect(state(w).masterDraft.name).toBe('未保存的新名称')
    expect(state(version).selectedId).toBe(13)
    expect(state(version).draft.drawingFileId).toBe(103)
    expect(state(w).masterDetail.defaultVersionId).toBe(11)
    state(w).masterTab = 'basic'; await flushPromises(); await state(w).saveMaster()
    expect(api.edit).toHaveBeenCalledWith(1, expect.objectContaining({ name: '未保存的新名称', expectedRevision: 4 }))
    expect(api.createVersion).toHaveBeenCalledOnce(); expect(api.createWithInitialVersion).not.toHaveBeenCalled()
  })
  it('保存基本资料保留另一页签的未保存版本输入，并更新服务端返回的主档并发号', async () => {
    const w = mount(FilmManagement, { global }); wrappers.push(w); await flushPromises()
    await state(w).openMaster({ artworkId: 1 }); state(w).masterTab = 'version'; await flushPromises()
    const version = w.findComponent(FilmVersionPanel)
    await state(version).selectVersion(12); await flushPromises()
    await w.find('textarea[aria-label="版本技术要求"]').setValue('尚未保存的技术要求')
    state(w).masterTab = 'basic'; await flushPromises()
    api.edit.mockResolvedValueOnce({ data: { artworkId: 1, revision: 4 } })
    await state(w).saveMaster(); await flushPromises()
    expect(state(w).masterVisible).toBe(true)
    expect(state(version).draft.technicalSpec).toBe('尚未保存的技术要求')
    expect(state(w).masterDetail.revision).toBe(4)
    expect(api.editVersion).not.toHaveBeenCalled()
    const first = api.edit.mock.calls[0][1]
    state(w).masterDraft.name = '再次修改名称'
    await state(w).saveMaster()
    expect(api.edit.mock.calls[1][1].expectedRevision).toBe(4)
    expect(api.edit.mock.calls[1][1].requestId).not.toBe(first.requestId)
  })
})

describe('统一版本编辑保存', () => {
  it('草稿失败保留输入、附件和请求号，成功才清理队列', async () => {
    const w = panel(); await flushPromises(); await state(w).selectVersion(12); await flushPromises()
    await w.find('textarea[aria-label="版本技术要求"]').setValue('改后要求')
    uploader(w).pending = [{ attachmentId: 100, documentType: 'FILM' }]
    api.editVersion.mockRejectedValueOnce(new Error('版本已变化'))
    await state(w).save()
    expect(w.text()).toContain('版本已变化'); expect(uploader(w).pending).toHaveLength(1)
    const first = api.editVersion.mock.calls[0]
    expect(first).toEqual([12, expect.objectContaining({ expectedRevision: 6, technicalSpec: '改后要求', drawingFileId: 100, drawingDocumentType: 'FILM' })])
    await state(w).save(); expect(api.editVersion.mock.calls[1]).toEqual(first)
    expect(uploader(w).pending).toEqual([]); expect(w.emitted('saved')).toEqual([[12]])
  })
  it('新建版本不覆盖发布版，不继承未选择的旧图纸，可一次保存新图纸', async () => {
    const w = panel(); await flushPromises()
    await state(w).save(); expect(api.editVersion).not.toHaveBeenCalled()
    await state(w).createVersion(); await flushPromises()
    expect(state(w).draft.drawingFileId).toBeUndefined()
    expect(w.findComponent(FilmVersionFields).props('sourceId')).toBeUndefined()
    uploader(w).pending = [{ attachmentId: 101, documentType: 'FILM' }]
    await state(w).save()
    expect(api.createVersion).toHaveBeenCalledWith(1, expect.objectContaining({ expectedRevision: 3, versionNo: 'V3', drawingFileId: 101, drawingDocumentType: 'FILM' }))
    expect(api.editVersion).not.toHaveBeenCalled(); expect(w.emitted('saved')).toEqual([[13]])
  })
  it('上传、重复提交与未选附件类型均拦截，重试保存使用正确草稿并发号', async () => {
    const w = panel(); await flushPromises(); await state(w).selectVersion(12); await flushPromises()
    const upload = uploader(w); upload.uploading = true; await state(w).save(); expect(api.editVersion).not.toHaveBeenCalled()
    upload.uploading = false; upload.pending = [{ attachmentId: 102 }]; await state(w).save()
    expect(messages.warning).toHaveBeenCalledWith('请选择图纸资料类型（二级）')
    upload.pending = [{ attachmentId: 102, documentType: 'FILM' }]
    let finish!: (value: any) => void; api.editVersion.mockReturnValueOnce(new Promise(resolve => { finish = resolve }))
    const first = state(w).save(); await state(w).save(); expect(api.editVersion).toHaveBeenCalledOnce()
    finish({ data: { versionId: 12 } }); await first
  })
  it('切换版本前提示未保存内容，取消切换保留输入，移除图纸只随版本保存', async () => {
    const w = panel(); await flushPromises(); await state(w).selectVersion(12); await flushPromises()
    state(w).draft.technicalSpec = '未保存内容'
    confirm.mockRejectedValueOnce('cancel'); await state(w).selectVersion(11)
    expect(state(w).selectedId).toBe(12); expect(state(w).draft.technicalSpec).toBe('未保存内容')
    await state(w).selectVersion(11); expect(state(w).selectedId).toBe(11)
    await state(w).selectVersion(12); await flushPromises()
    state(w).removeDrawing(); expect(api.editVersion).not.toHaveBeenCalled()
    await state(w).save(); expect(api.editVersion).toHaveBeenCalledWith(12, expect.objectContaining({ drawingFileId: undefined }))
  })
  it.each([Status.REVIEW, Status.APPROVED, Status.DISABLED])('非草稿状态 $label 保持只读', async status => {
    const data = art(); data.versions![0].status = status.value
    const w = panel(data); await flushPromises()
    expect(w.findComponent(FilmVersionFields).props('readOnly')).toBe(true)
    await state(w).save(); expect(api.editVersion).not.toHaveBeenCalled()
  })
})
