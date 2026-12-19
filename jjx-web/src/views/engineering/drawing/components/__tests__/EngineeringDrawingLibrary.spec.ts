vi.mock('element-plus/es/components/base/style/css', () => ({}))
vi.mock('element-plus/es/components/loading/style/css', () => ({}))
vi.mock('element-plus/es/components/message/style/css', () => ({}))
vi.mock('element-plus/es/components/message-box/style/css', () => ({}))
vi.mock('element-plus/es/components/alert/style/css', () => ({}))
vi.mock('element-plus/es/components/button/style/css', () => ({}))
vi.mock('element-plus/es/components/card/style/css', () => ({}))
vi.mock('element-plus/es/components/table/style/css', () => ({}))
vi.mock('element-plus/es/components/table-column/style/css', () => ({}))
vi.mock('element-plus/es/components/dialog/style/css', () => ({}))
vi.mock('element-plus/es/components/descriptions/style/css', () => ({}))
vi.mock('element-plus/es/components/descriptions-item/style/css', () => ({}))
vi.mock('element-plus/es/components/select/style/css', () => ({}))
vi.mock('element-plus/es/components/option/style/css', () => ({}))
vi.mock('element-plus/es/components/input/style/css', () => ({}))
vi.mock('element-plus/es/components/checkbox/style/css', () => ({}))
vi.mock('element-plus/es/components/tag/style/css', () => ({}))
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { ElAlert, ElOptionGroup } from 'element-plus'
import EngineeringDrawingLibrary from '../EngineeringDrawingLibrary.vue'
import EngineeringImages from '@/views/engineering/images/index.vue'
import EngineeringImageTypeSelect from '@/components/engineering/EngineeringImageTypeSelect.vue'
const imageApi = vi.hoisted(() => ({ list: vi.fn() }))
vi.mock('@/api/engineering/images', () => ({ engineeringImageApi: imageApi }))
vi.mock('vue-router', async (importOriginal) => ({
  ...(await importOriginal<typeof import('vue-router')>()),
  useRoute: () => ({ query: {} }),
  useRouter: () => ({ push: vi.fn() }),
}))
vi.mock('@/api/product', () => ({
  getFullProduct: vi.fn().mockResolvedValue({
    data: { product: { productId: 42, productCode: 'P42', productName: '产品' } },
  }),
  listProductPage: vi.fn().mockResolvedValue({ data: { records: [], total: 0 } }),
}))
const api = vi.hoisted(() => ({
  get: vi.fn(),
  saveDraft: vi.fn(),
  responsibleUsers: vi.fn(),
  history: vi.fn(),
  documentTypes: vi.fn(),
  listRefs: vi.fn(),
}))
const messages = vi.hoisted(() => ({
  success: vi.fn(),
  error: vi.fn(),
  info: vi.fn(),
  warning: vi.fn(),
  confirm: vi.fn(),
}))
vi.mock('@/api/product/workSpec', async (original) => ({
  ...(await original<typeof import('@/api/product/workSpec')>()),
  productWorkSpecApi: api,
}))
vi.mock('@/api/system/attachmentRef', () => ({ attachmentRefApi: api }))
vi.mock('@/api/system/attachment', () => ({
  attachmentApi: { list: async () => ({ data: [] }), downloadUrl: (id: number) => `/download/${id}` },
}))
vi.mock('@/store/modules/user', () => ({
  useUserStore: () => ({ userId: 7, permissions: ['*'], roles: [], hasPermission: () => true }),
}))
vi.mock('element-plus', async (original) => ({
  ...(await original<typeof import('element-plus')>()),
  ElMessage: messages,
  ElMessageBox: { confirm: messages.confirm },
}))
vi.mock('@/components/attachment/AttachmentUpload.vue', () => ({
  default: {
    props: ['session', 'ownership', 'disabled', 'blockedReason'],
    template:
      "<button class=\"upload-stub\" :disabled=\"disabled\" :data-blocked-reason=\"blockedReason\" @click=\"$emit('uploaded',{pending:{attachmentId:3,requestKey:'request-0000000001',fileName:'new.pdf',fileSize:3,state:'pending',createdAt:'2026-10-19'}})\">上传附件</button>",
  },
}))
vi.mock('@/views/engineering/product-spec/components/ProductWorkSpecVersionPanel.vue', () => ({
  default: { template: '<div />' },
}))
const wrappers: ReturnType<typeof mount>[] = []
function response(ids = [1, 2], revision = 'r1', documentType = 'STRUCTURE_DRAWING') {
  return {
    data: {
      revision,
      draftManaged: true,
      preparedById: 7,
      preparedByName: '工程甲',
      draftAttachments: ids.map((attachmentId) => ({
        attachmentId,
        documentType,
        print: true,
      })),
      draftFiles: ids.map((attachmentId) => ({
        refId: attachmentId + 100,
        attachmentId,
        fileName: attachmentId + '.pdf',
        documentType,
      })),
    },
  }
}
beforeEach(() => {
  vi.clearAllMocks()
  localStorage.clear()
  imageApi.list.mockResolvedValue({
    data: { missingRequired: [], missingOptional: [], total: 0 },
  })
  api.get.mockResolvedValue(response())
  api.documentTypes.mockResolvedValue({
    data: [
      { code: 'ENGINEERING_DOC', name: '工程技术资料' },
      ...['STRUCTURE_DRAWING', 'PANEL_DRAWING', 'BOM', 'WORK_INSTRUCTION'].map((code) => ({
        code,
        name: code,
        isActive: 1,
        parentCode: 'ENGINEERING_DOC', sources: ['product', 'work_spec'],
      })),
      {
        code: 'EXPLODED_VIEW',
        name: '爆炸图',
        isActive: 1,
        parentCode: 'ENGINEERING_DOC',
        sources: ['product', 'work_spec'],
        dupPolicy: 'BLOCK',
      },
      {
        code: 'LEGACY_TEST',
        name: '历史图',
        isActive: 1,
        legacy: 1,
        parentCode: 'ENGINEERING_DOC',
        sources: ['product', 'work_spec'],
      },
    ],
  })
  api.listRefs.mockResolvedValue({ data: [] })
  api.responsibleUsers.mockResolvedValue({ data: [{ id: 7, name: '工程甲' }] })
  api.saveDraft.mockImplementation(async (_id, body) =>
    response(
      body.attachments.map((f: any) => f.attachmentId),
      'r2'
    )
  )
  messages.confirm.mockResolvedValue(true)
})
afterEach(() => wrappers.splice(0).forEach((w) => w.unmount()))
async function setup() {
  const w = mount(EngineeringDrawingLibrary, {
    props: { productId: 42, productCode: 'P42', productName: '产品' },
    global: { directives: { loading: () => {} } },
  })
  wrappers.push(w)
  await flushPromises()
  return w
}
describe('工程图集采用作业规范草稿', () => {
  it('新上传会话使用work_spec，读取清单保留历史product和新来源', async () => {
    const value = response()
    Object.assign(value.data.draftFiles[0], { sourceType: 'product' })
    Object.assign(value.data.draftFiles[1], { sourceType: 'work_spec' })
    api.get.mockResolvedValue(value)
    const w = await setup()
    const draft = (w.vm as any).$.setupState.draft
    expect(draft.session.refs.value.map((r: any) => r.sourceType)).toEqual(['product', 'work_spec'])
    // 新上传会话走 work_spec（原 AttachmentManager 已随单入口重构移除，改从会话状态断言）。
    expect(draft.session.sourceType.value).toBe('work_spec')
    expect(draft.engineeringTypes.value.length).toBe(5)
    expect(draft.engineeringTypes.value.every((type: any) => type.parentCode === 'ENGINEERING_DOC')).toBe(true)
  })
  it('按内容hash提示同内容异名重复，同名异内容不误报', async () => {
    const w = await setup()
    const draft = (w.vm as any).$.setupState.draft
    draft.session.refs.value[0].sha256 = 'same-content'
    const state = (w.vm as any).$.setupState
    state.uploaded({
      pending: {
        attachmentId: 3,
        requestKey: 'key-0000000000001',
        fileName: 'renamed.pdf',
        fileSize: 5,
        sha256: 'same-content',
        state: 'pending',
        createdAt: '2026-10-19',
      },
    })
    expect(messages.info).toHaveBeenCalledWith('已有相同内容的文件，请检查后保存')
    messages.info.mockClear()
    state.uploaded({
      pending: {
        attachmentId: 4,
        requestKey: 'key-0000000000002',
        fileName: '1.pdf',
        fileSize: 5,
        sha256: 'different-content',
        state: 'pending',
        createdAt: '2026-10-19',
      },
    })
    expect(messages.info).not.toHaveBeenCalled()
  })
  it('新上传与管理组件共享会话，移除暂存，保存使用完整最终清单', async () => {
    const w = await setup()
    const state = (w.vm as any).$.setupState
    // 附件清单改为表格行内“移除”（原 AttachmentManager 的 .remove-stub 已移除）。
    const removeFirst = w.findAll('button').find((button) => button.text() === '移除')
    expect(removeFirst).toBeTruthy()
    await removeFirst!.trigger('click')
    await w.get('.upload-stub').trigger('click')
    await flushPromises()
    state.setRowDocumentType({ attachmentId: 3 }, 'STRUCTURE_DRAWING')
    expect(api.saveDraft).not.toHaveBeenCalled()
    expect(w.text()).not.toContain('设现行')
    expect(w.text()).not.toContain('下发')
    expect(w.text()).not.toContain('图纸版本')
    await w
      .findAll('button')
      .find((b) => b.text() === '保存草稿')!
      .trigger('click')
    await flushPromises()
    expect(api.saveDraft).toHaveBeenCalledWith(
      42,
      expect.objectContaining({
        revision: 'r1',
        attachments: [
          expect.objectContaining({ attachmentId: 2 }),
          expect.objectContaining({ attachmentId: 3 }),
        ],
      })
    )
    expect(messages.success).toHaveBeenCalledWith('草稿已保存')
  })
  it('保存失败保留输入和附件；取消改动后重读已保存草稿', async () => {
    const w = await setup()
    const state = (w.vm as any).$.setupState
    await flushPromises()
    await w.get('.upload-stub').trigger('click')
    state.setRowDocumentType({ attachmentId: 3 }, 'STRUCTURE_DRAWING')
    api.saveDraft.mockRejectedValueOnce(new Error('save failed'))
    await w
      .findAll('button')
      .find((b) => b.text() === '保存草稿')!
      .trigger('click')
    await flushPromises()
    expect(messages.error).toHaveBeenCalledWith('save failed')
    expect(messages.success).not.toHaveBeenCalled()
    expect((w.vm as any).$.setupState.draft.session.pendingCount.value).toBe(1)
    await w
      .findAll('button')
      .find((b) => b.text() === '取消未保存改动')!
      .trigger('click')
    await flushPromises()
    expect((w.vm as any).$.setupState.draft.session.pendingCount.value).toBe(0)
    expect((w.vm as any).$.setupState.draft.files.value.map((f: any) => f.attachmentId)).toEqual([
      1, 2,
    ])
  })
})

it('上传选项来自工程字典，旧固定categories不截断BOM/作业指导书', async () => {
  const w = await setup()
  await w.setProps({ categories: ['STRUCTURE_DRAWING'] })
  const state = (w.vm as any).$.setupState
  expect(state.docTypes.map((type: any) => type.code)).toContain('BOM')
  expect(state.docTypes.map((type: any) => type.code)).toContain('WORK_INSTRUCTION')
  await w.get('.upload-stub').trigger('click')
  state.setRowDocumentType({ attachmentId: 3 }, 'BOM')
  await state.save()
  expect(api.saveDraft).toHaveBeenCalledWith(
    42,
    expect.objectContaining({
      attachments: expect.arrayContaining([
        expect.objectContaining({ attachmentId: 3, documentType: 'BOM' }),
      ]),
    })
  )
})

describe('工程图集先上传后选择资料类型', () => {
  it('未预选类型也能上传：清单出现类型为空的行，不默认结构图', async () => {
    const w = await setup()
    const state = (w.vm as any).$.setupState
    expect(state.uploadTypeAvailable).toBe(true)
    expect(state.uploadBlockedReason).toBe('')
    expect(w.get('.upload-stub').attributes('disabled')).toBeUndefined()
    await w.get('.upload-stub').trigger('click')
    await flushPromises()
    expect(messages.warning).not.toHaveBeenCalledWith('先选择资料类型再上传')
    expect(state.draft.session.pendingCount.value).toBe(1)
    const pending = state.draft.files.value.find((file: any) => file.attachmentId === 3)
    expect(pending.documentType).toBe('')
  })
  it('清单行逐条选择类型；历史附件可改，保存按所选类型提交', async () => {
    const w = await setup()
    const state = (w.vm as any).$.setupState
    await w.get('.upload-stub').trigger('click')
    await flushPromises()
    state.setRowDocumentType({ attachmentId: 3 }, 'PANEL_DRAWING')
    state.setRowDocumentType({ attachmentId: 2 }, 'BOM')
    await state.save()
    expect(api.saveDraft).toHaveBeenCalledWith(
      42,
      expect.objectContaining({
        attachments: expect.arrayContaining([
          expect.objectContaining({ attachmentId: 1, documentType: 'STRUCTURE_DRAWING' }),
          expect.objectContaining({ attachmentId: 2, documentType: 'BOM' }),
          expect.objectContaining({ attachmentId: 3, documentType: 'PANEL_DRAWING' }),
        ]),
      })
    )
    expect(messages.success).toHaveBeenCalledWith('草稿已保存')
  })
  it('多个待保存附件可分别选择不同类型，互不影响', async () => {
    const w = await setup()
    const state = (w.vm as any).$.setupState
    await w.get('.upload-stub').trigger('click')
    state.uploaded({
      pending: {
        attachmentId: 4,
        requestKey: 'key-0000000000004',
        fileName: 'four.pdf',
        fileSize: 4,
        state: 'pending',
        createdAt: '2026-10-19',
      },
    })
    state.setRowDocumentType({ attachmentId: 3 }, 'PANEL_DRAWING')
    state.setRowDocumentType({ attachmentId: 4 }, 'WORK_INSTRUCTION')
    await state.save()
    const sent = api.saveDraft.mock.calls[0][1].attachments
    expect(sent.find((file: any) => file.attachmentId === 3).documentType).toBe('PANEL_DRAWING')
    expect(sent.find((file: any) => file.attachmentId === 4).documentType).toBe('WORK_INSTRUCTION')
  })
  it('待归类附件允许先存草稿，补选类型后按所选类型提交', async () => {
    const w = await setup()
    const state = (w.vm as any).$.setupState
    await w.get('.upload-stub').trigger('click')
    await flushPromises()
    // 存草稿允许待归类附件（dev-20261204-004：允许待归类附件存草稿，定版时才拦）。
    const check = await state.draft.validateBeforeSave()
    expect(check.ok).toBe(true)
    await state.save()
    expect(api.saveDraft).toHaveBeenCalledTimes(1)
    expect(
      api.saveDraft.mock.calls[0][1].attachments.find((file: any) => file.attachmentId === 3)
        .documentType || ''
    ).toBe('')
    expect(messages.success).toHaveBeenCalledWith('草稿已保存')
    state.setRowDocumentType({ attachmentId: 3 }, 'PANEL_DRAWING')
    await state.save()
    expect(api.saveDraft).toHaveBeenCalledTimes(2)
    expect(
      api.saveDraft.mock.calls[1][1].attachments.find((file: any) => file.attachmentId === 3)
        .documentType
    ).toBe('PANEL_DRAWING')
    expect(messages.success).toHaveBeenCalledWith('草稿已保存')
  })
  it('资料类型已停用（不在工程字典内）时阻止保存，提示列出文件名且不调用保存接口', async () => {
    const w = await setup()
    const state = (w.vm as any).$.setupState
    await w.get('.upload-stub').trigger('click')
    await flushPromises()
    state.setRowDocumentType({ attachmentId: 3 }, 'RETIRED_TYPE')
    const check = await state.draft.validateBeforeSave()
    expect(check.ok).toBe(false)
    expect(check.message).toContain('资料类型已停用或非工程技术资料')
    expect(check.message).toContain('new.pdf')
    await state.save()
    expect(api.saveDraft).not.toHaveBeenCalled()
    expect(messages.error).toHaveBeenCalledWith(expect.stringContaining('停用'))
    expect(messages.success).not.toHaveBeenCalled()
  })
  it('切换产品重新加载后，类型按服务端保存值恢复', async () => {
    const w = await setup()
    const state = (w.vm as any).$.setupState
    api.get.mockResolvedValue(response([1, 2], 'r9', 'PANEL_DRAWING'))
    await w.setProps({ productId: 43, productCode: 'P43' })
    await flushPromises()
    expect(state.draft.files.value.map((file: any) => file.documentType)).toEqual([
      'PANEL_DRAWING',
      'PANEL_DRAWING',
    ])
  })
  it('历史类型不出现在可选类型里，同类型重复选按拦截策略生效', async () => {
    const w = await setup()
    const state = (w.vm as any).$.setupState
    expect(state.docTypes.map((type: any) => type.code)).not.toContain('LEGACY_TEST')
    await w.get('.upload-stub').trigger('click')
    await flushPromises()
    state.setRowDocumentType({ attachmentId: 3 }, 'EXPLODED_VIEW')
    state.setRowDocumentType({ attachmentId: 1 }, 'EXPLODED_VIEW')
    expect(messages.error).toHaveBeenCalledWith(expect.stringContaining('只允许一张'))
    expect(
      state.draft.files.value.find((file: any) => file.attachmentId === 1).documentType
    ).toBe('STRUCTURE_DRAWING')
  })
  it('字典不可用：上传禁用并提示，不能上传', async () => {
    api.documentTypes.mockRejectedValueOnce(new Error('字典不可用'))
    const w = await setup()
    const state = (w.vm as any).$.setupState
    expect(state.uploadTypeAvailable).toBe(false)
    expect(state.uploadBlockedReason).toBe('资料类型不可用，暂不能上传')
    expect(w.get('.upload-stub').attributes('disabled')).toBeDefined()
    expect(w.text()).toContain('资料类型不可用，暂不能上传，请重试加载')
    expect(messages.error).toHaveBeenCalled()
  })
  it('资料类型下拉按部位分组并按产品现有部位过滤（dev-20261211-015）', async () => {
    api.documentTypes.mockResolvedValue({
      data: [
        { code: 'ENGINEERING_DOC', name: '工程技术资料' },
        { code: 'ENG_PNL', name: '面板', isActive: 1, parentCode: 'ENGINEERING_DOC' },
        { code: 'ENG_UPR', name: '上线', isActive: 1, parentCode: 'ENGINEERING_DOC' },
        { code: 'ENG_DD', name: '刀模设计', isActive: 1, parentCode: 'ENGINEERING_DOC' },
        ...[
          ['ENG_PNL_PM', '印刷主图·面板', 'ENG_PNL', '面板', '印刷主图'],
          ['ENG_UPR_PM', '印刷主图·上线', 'ENG_UPR', '上线', '印刷主图'],
          ['ENG_DD_FE', '刀模设计·正面刀锋图', 'ENG_DD', '刀模设计', '正面刀锋图'],
        ].map(([code, name, parentCode, categoryName, subTypeName]) => ({
          code,
          name,
          parentCode,
          categoryName,
          subTypeName,
          isActive: 1,
          sources: ['work_spec'],
        })),
        {
          code: 'ENG_STR',
          name: '结构图',
          parentCode: 'ENGINEERING_DOC',
          categoryName: '结构图',
          isActive: 1,
          sources: ['work_spec'],
        },
      ],
    })
    const w = mount(EngineeringDrawingLibrary, {
      props: {
        productId: 42,
        productCode: 'P42',
        productName: '产品',
        availableGroups: ['PANEL'],
      },
      global: { directives: { loading: () => {} } },
    })
    wrappers.push(w)
    await flushPromises()
    const select = w.findAllComponents(EngineeringImageTypeSelect)[0]
    expect(select.props('availableGroups')).toEqual(['PANEL'])
    const groupLabels = select
      .findAllComponents(ElOptionGroup)
      .map((group) => group.props('label'))
    expect(groupLabels).toEqual(['面板', '刀模设计', '其他'])
  })
})

function alertByTitle(wrapper: ReturnType<typeof mount>, title: string) {
  return wrapper.findAllComponents(ElAlert).find((alert) => alert.props('title') === title)
}

describe('图片校验区（dev-20261219-006）', () => {
  it('必需缺失显示红色、建议补充显示黄色', async () => {
    imageApi.list.mockResolvedValue({
      data: { missingRequired: ['面板·印刷主图'], missingOptional: ['爆炸图'], total: 2 },
    })
    const w = await setup()
    const required = alertByTitle(w, '必需图片缺失：面板·印刷主图')
    expect(required).toBeTruthy()
    expect(required!.props('type')).toBe('error')
    const optional = alertByTitle(w, '建议补充：爆炸图（可继续提交定版）')
    expect(optional).toBeTruthy()
    expect(optional!.props('type')).toBe('warning')
  })

  it('必需与建议项都齐全时显示绿色通过', async () => {
    imageApi.list.mockResolvedValue({
      data: { missingRequired: [], missingOptional: [], total: 3 },
    })
    const w = await setup()
    const passed = alertByTitle(w, '图片校验通过：工程图片齐全（3 份）')
    expect(passed).toBeTruthy()
    expect(passed!.props('type')).toBe('success')
  })

  it('保存后重新拉取校验结果', async () => {
    imageApi.list
      .mockResolvedValueOnce({
        data: { missingRequired: ['正视图'], missingOptional: [], total: 1 },
      })
      .mockResolvedValueOnce({
        data: { missingRequired: [], missingOptional: [], total: 2 },
      })
    const w = await setup()
    await flushPromises()
    expect(w.text()).toContain('必需图片缺失：正视图')
    await w
      .findAll('button')
      .find((button) => button.text() === '保存草稿')!
      .trigger('click')
    await flushPromises()
    expect(imageApi.list).toHaveBeenCalledTimes(2)
    expect(w.text()).toContain('图片校验通过：工程图片齐全（2 份）')
    expect(w.text()).not.toContain('必需图片缺失：正视图')
  })

  it('上传与修改资料类型后刷新校验，并标注保存后重新校验', async () => {
    imageApi.list.mockResolvedValue({
      data: { missingRequired: ['正视图'], missingOptional: [], total: 1 },
    })
    const w = await setup()
    await flushPromises()
    expect(imageApi.list).toHaveBeenCalledTimes(1)
    await w.get('.upload-stub').trigger('click')
    await flushPromises()
    expect(imageApi.list).toHaveBeenCalledTimes(2)
    expect(w.text()).toContain('保存后重新校验')
    const state = (w.vm as any).$.setupState
    state.setRowDocumentType({ attachmentId: 2 }, 'PANEL_DRAWING')
    await flushPromises()
    expect(imageApi.list).toHaveBeenCalledTimes(3)
    expect(w.text()).toContain('保存后重新校验')
  })

  it('接口失败与空数据明确提示，且不阻断上传', async () => {
    imageApi.list.mockRejectedValueOnce(new Error('接口不可用'))
    const w = await setup()
    await flushPromises()
    expect(w.text()).toContain('图片校验加载失败：接口不可用')
    expect(w.get('.upload-stub').attributes('disabled')).toBeUndefined()
    imageApi.list.mockResolvedValueOnce({ data: {} })
    await w
      .findAll('button')
      .find((button) => button.text() === '重试')!
      .trigger('click')
    await flushPromises()
    expect(w.text()).toContain('未获取到图片校验结果，请重试')
    await w.get('.upload-stub').trigger('click')
    await flushPromises()
    expect((w.vm as any).$.setupState.draft.session.pendingCount.value).toBe(1)
  })

  it('外层图片页与弹窗组件显示同一校验结果和文案', async () => {
    imageApi.list.mockResolvedValue({
      data: {
        productId: 42,
        productCode: 'P42',
        machineModel: 'M1',
        types: [],
        imageTypes: [],
        missingRequired: ['面板·印刷主图'],
        missingOptional: ['爆炸图'],
        total: 0,
        pageNum: 1,
        pageSize: 1,
        rows: [],
      },
    })
    const page = mount(EngineeringImages, {
      props: { fixedProductId: 42 },
      global: {
        directives: { loading: () => {} },
        stubs: { ElDialog: true, ProductSelector: true },
      },
    })
    wrappers.push(page)
    await flushPromises()
    expect(page.text()).toContain('必需图片缺失：面板·印刷主图')
    expect(page.text()).toContain('建议补充：爆炸图（可继续提交定版）')
    const library = await setup()
    await flushPromises()
    expect(library.text()).toContain('必需图片缺失：面板·印刷主图')
    expect(library.text()).toContain('建议补充：爆炸图（可继续提交定版）')
  })
})

describe('制定负责人锁（dev-20261020-013）', () => {
  it('非负责人只能查看：隐藏保存/上传/排序/负责人下拉', async () => {
    api.get.mockResolvedValue({
      data: { ...response().data, preparedById: 8, preparedByName: '工程乙' },
    })
    const w = await setup()
    const state = (w.vm as any).$.setupState
    expect(state.draft.isOwner.value).toBe(false)
    expect(state.canEditSpec).toBe(false)
    expect(w.text()).toContain('当前由 工程乙 制定，你只能查看')
    expect(w.findAll('button').some((b) => b.text() === '保存草稿')).toBe(false)
    expect(w.find('.upload-stub').exists()).toBe(false)
    expect(w.findAll('.el-select').length).toBe(0)
    expect(w.text()).toContain('制定中')
  })
  it('负责人转交走独立入口，不混入附件草稿保存', async () => {
    const w = await setup()
    const state = (w.vm as any).$.setupState
    expect(state.draft.canTransfer.value).toBe(true)
    await state.save()
    expect(messages.confirm).not.toHaveBeenCalled()
    expect(api.saveDraft).toHaveBeenCalledWith(42, expect.objectContaining({ preparedById: 7 }))
  })
})
