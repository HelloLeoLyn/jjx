import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, shallowMount } from '@vue/test-utils'
import ResourcePage from '../index.vue'
import { DieStatusEnum } from '@/enums/engineering/resource'

const mocks = vi.hoisted(() => ({
  api: { dies: vi.fn(), frames: vi.fn(), products: vi.fn(), saveDie: vi.fn() },
  refs: { tempUpload: vi.fn(), createRef: vi.fn(), listRefs: vi.fn() },
  attachments: { list: vi.fn(), upload: vi.fn(), remove: vi.fn(), downloadUrl: () => '' },
  requestGet: vi.fn(),
  message: { warning: vi.fn(), success: vi.fn(), error: vi.fn(), info: vi.fn() },
}))
vi.mock('vue-router', async original => ({
  ...(await original<typeof import('vue-router')>()),
  useRoute: () => ({ name: 'EngineeringDieResource' }),
}))
vi.mock('@/api/engineering/resource', () => ({ engineeringResourceApi: mocks.api }))
vi.mock('@/api/system/attachment', () => ({ attachmentApi: mocks.attachments }))
vi.mock('@/api/system/attachmentRef', () => ({ attachmentRefApi: mocks.refs }))
vi.mock('@/directives', () => ({ hasPermi: () => true, hasRole: () => true }))
vi.mock('@/utils/request', () => ({ default: { get: mocks.requestGet } }))
vi.mock('@/api/product', () => ({ searchProduct: vi.fn() }))
vi.mock('@/utils/format', () => ({ download: vi.fn() }))
vi.mock('element-plus', async original => ({
  ...(await original<typeof import('element-plus')>()),
  ElMessage: mocks.message,
}))

const wrappers: ReturnType<typeof shallowMount>[] = []
function render() {
  const w = shallowMount(ResourcePage, {
    global: {
      renderStubDefaultSlot: true,
      directives: { hasPermi: () => {}, loading: () => {} },
      stubs: {
        ElCard: { template: '<section><slot name="header"/><slot/></section>' },
        ElTable: { props: ['data'], template: '<div><slot/></div>' },
        ElTableColumn: { template: '<span />' },
        ElDialog: {
          props: ['modelValue'],
          template: '<aside v-if="modelValue"><slot/><slot name="footer"/></aside>',
        },
        ElDrawer: { props: ['modelValue'], template: '<aside v-if="modelValue"><slot/></aside>' },
        ElUpload: { template: '<span><slot/></span>' },
        Pagination: true,
        TableActionColumn: true,
      },
    },
  })
  wrappers.push(w)
  return w
}
const state = (w: ReturnType<typeof shallowMount>) => (w.vm as any).$.setupState

let uid = 0
function file(name: string, size = 1024) {
  const raw = new File(['x'], name)
  Object.defineProperty(raw, 'size', { value: size })
  ;(raw as any).uid = ++uid
  return raw
}

beforeEach(() => {
  vi.clearAllMocks()
  mocks.api.dies.mockResolvedValue({ data: { records: [], total: 0 } })
  mocks.api.products.mockResolvedValue({ data: [] })
  mocks.api.saveDie.mockResolvedValue({ data: 9 })
  mocks.refs.tempUpload.mockResolvedValue({ data: 31 })
  mocks.refs.createRef.mockResolvedValue({ data: 100 })
  mocks.refs.listRefs.mockResolvedValue({ data: [] })
  mocks.attachments.list.mockResolvedValue({ data: [] })
  mocks.requestGet.mockResolvedValue(new Blob([new Uint8Array([1, 2, 3])], { type: 'image/png' }))
})
afterEach(() => {
  wrappers.splice(0).forEach(w => w.unmount())
})

let blobSeq = 0
beforeEach(() => {
  blobSeq = 0
  Object.defineProperty(URL, 'createObjectURL', {
    configurable: true,
    value: vi.fn(() => `blob:mock-${++blobSeq}`),
  })
  Object.defineProperty(URL, 'revokeObjectURL', { configurable: true, value: vi.fn() })
})

describe('刀模弹窗预上传图纸（dev-20261211-024）', () => {
  it('非白名单类型在选文件时就被拒绝，不发上传请求', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    expect(s.beforeDieFileUpload(file('tool.exe'))).toBe(false)
    expect(mocks.message.warning).toHaveBeenCalledWith(expect.stringContaining('EMF'))
    expect(mocks.refs.tempUpload).not.toHaveBeenCalled()
    expect(s.diePendingFiles).toHaveLength(0)
  })

  it('超过 10MB 的文件不进入待上传列表', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    expect(s.beforeDieFileUpload(file('big.pdf', 11 * 1024 * 1024))).toBe(false)
    expect(mocks.message.warning).toHaveBeenCalledWith('单个文件不能超过 10MB')
    expect(s.diePendingFiles).toHaveLength(0)
  })

  it('选完即预上传，分类固定 DIE_DRAWING，成功后记录 attachmentId', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    const raw = file('刀模图.emf')
    expect(s.beforeDieFileUpload(raw)).toBe(true)
    await s.uploadDieFile({ file: raw })
    await flushPromises()
    expect(mocks.refs.tempUpload).toHaveBeenCalledWith(
      raw,
      expect.stringMatching(/^die-[A-Za-z0-9-]{16,}$/),
      expect.any(Function),
      { category: 'DIE_DRAWING' }
    )
    expect(s.diePendingFiles[0].status).toBe('done')
    expect(s.diePendingFiles[0].attachmentId).toBe(31)
  })

  it('保存时先建单，再用返回的 dieId 关联预上传附件', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    s.dieForm.machineModels = ['AD-001']
    s.dieForm.locationId = 121
    Object.assign(s.dieForm, { managementMode: 'SET', quantity: 5, members: [] })
    const raw = file('刀模图.emf')
    s.beforeDieFileUpload(raw)
    await s.uploadDieFile({ file: raw })
    await s.saveDie()
    await flushPromises()
    expect(mocks.api.saveDie).toHaveBeenCalledWith(expect.objectContaining({ machineModels: ['AD-001'] }))
    expect(mocks.refs.createRef).toHaveBeenCalledWith({
      attachmentId: 31,
      sourceType: 'engineering_die',
      sourceId: 9,
    })
    expect(mocks.message.success).toHaveBeenCalledWith('已保存并关联图纸')
  })

  it('文件还在上传时不允许保存，避免建单后空关联', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    s.dieForm.machineModels = ['AD-001']
    s.beforeDieFileUpload(file('刀模图.emf'))
    await s.saveDie()
    expect(mocks.message.warning).toHaveBeenCalledWith('文件正在上传，请稍候再保存')
    expect(mocks.api.saveDie).not.toHaveBeenCalled()
  })

  it('附件上传失败不回退刀模，提示未关联可重传', async () => {
    mocks.refs.tempUpload.mockRejectedValueOnce(new Error('网络异常'))
    const w = render()
    await flushPromises()
    const s = state(w)
    s.dieForm.machineModels = ['AD-001']
    s.dieForm.locationId = 121
    Object.assign(s.dieForm, { managementMode: 'SET', quantity: 5, members: [] })
    const raw = file('刀模图.emf')
    s.beforeDieFileUpload(raw)
    await s.uploadDieFile({ file: raw })
    await flushPromises()
    await s.saveDie()
    await flushPromises()
    expect(mocks.api.saveDie).toHaveBeenCalled()
    expect(mocks.refs.createRef).not.toHaveBeenCalled()
    expect(mocks.message.warning).toHaveBeenCalledWith(expect.stringContaining('未关联'))
  })

  it('同刀模已有相同内容的图纸时只提示、不阻断保存', async () => {
    mocks.refs.listRefs.mockResolvedValue({
      data: [
        { refId: 1, attachmentId: 11, sha256: 'aaaa' },
        { refId: 2, attachmentId: 12, sha256: 'aaaa' },
      ],
    })
    const w = render()
    await flushPromises()
    const s = state(w)
    s.dieForm.machineModels = ['AD-001']
    s.dieForm.locationId = 121
    Object.assign(s.dieForm, { managementMode: 'SET', quantity: 5, members: [] })
    const raw = file('刀模图.emf')
    s.beforeDieFileUpload(raw)
    await s.uploadDieFile({ file: raw })
    await s.saveDie()
    await flushPromises()
    expect(mocks.refs.createRef).toHaveBeenCalled()
    expect(mocks.message.warning).toHaveBeenCalledWith(expect.stringContaining('组内容相同'))
  })

  it('编辑刀模时带入已有图纸名称，并清空上次待上传列表', async () => {
    mocks.attachments.list.mockResolvedValue({ data: [{ id: 7, fileName: '旧刀模图.emf' }] })
    const w = render()
    await flushPromises()
    const s = state(w)
    s.diePendingFiles.push({ uid: 1, name: '上一单.emf', raw: file('x.emf'), requestKey: 'k', attachmentId: 1, progress: 100, status: 'done' })
    await s.openDie({ die_id: 1, die_no: 'DM-000001', status: DieStatusEnum.AVAILABLE.value })
    expect(s.diePendingFiles).toHaveLength(0)
    expect(s.dieExistingFiles.map((f: any) => f.fileName)).toEqual(['旧刀模图.emf'])
  })
})
 
describe('刀模弹窗图纸缩略图（dev-20261211-028）', () => {
  it('选中的 PNG 立刻用本地文件显示缩略图', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    const raw = file('刀模图.png')
    s.beforeDieFileUpload(raw)
    expect(s.diePendingFiles[0].previewUrl).toMatch(/^blob:mock-/)
  })

  it('EMF 预上传成功后取服务端转出的缩略图', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    const raw = file('刀模图.emf')
    s.beforeDieFileUpload(raw)
    expect(s.diePendingFiles[0].previewUrl).toBeUndefined()
    await s.uploadDieFile({ file: raw })
    await flushPromises()
    expect(mocks.requestGet).toHaveBeenCalledWith(
      '/system/attachment/preview-image/31',
      { responseType: 'blob' }
    )
    expect(s.diePendingFiles[0].previewUrl).toMatch(/^blob:mock-/)
  })

  it('已有图纸按 PRINT 行取缩略图，没有 PRINT 时回退原图', async () => {
    mocks.attachments.list.mockResolvedValue({
      data: [
        { id: 6, fileRole: 'ORIGINAL', fileName: '刀模图.emf', drawingNo: 'DIE-1-a' },
        { id: 7, fileRole: 'PRINT', fileName: '刀模图_预览.png', drawingNo: 'DIE-1-a' },
        { id: 8, fileRole: 'ORIGINAL', fileName: '旧图.png', drawingNo: 'DIE-1-b' },
      ],
    })
    const w = render()
    await flushPromises()
    const s = state(w)
    await s.openDie({ die_id: 1, die_no: 'DM-000001' })
    await flushPromises()
    expect(s.dieExistingRows.map((row: any) => row.id)).toEqual([7, 8])
    expect(mocks.requestGet).toHaveBeenCalledWith('/system/attachment/preview-image/7', { responseType: 'blob' })
    expect(mocks.requestGet).toHaveBeenCalledWith('/system/attachment/preview-image/8', { responseType: 'blob' })
    expect(s.dieThumbUrls[8]).toMatch(/^blob:mock-/)
  })
})
