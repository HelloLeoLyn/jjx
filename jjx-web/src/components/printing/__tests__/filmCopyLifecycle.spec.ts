import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { defineComponent, h, KeepAlive, reactive, ref } from 'vue'
import Films from '@/views/product/film/model/films/index.vue'
import Copies from '@/views/product/film/model/copies/index.vue'
import Timeline from '../FilmCopyTimeline.vue'
import { attachmentApi } from '@/api/system/attachment'
import { FILM_SIZE_REQUIRED_MESSAGE } from '@/components/filmSize'

const api = vi.hoisted(() => ({
  films: vi.fn(),
  copies: vi.fn(),
  filmDetail: vi.fn(),
  pendingCopies: vi.fn(),
  issue: vi.fn(),
  issueVersion: vi.fn(),
  versionsByFilm: vi.fn(),
  receive: vi.fn(),
  split: vi.fn(),
  copyTimeline: vi.fn(),
  copyAction: vi.fn(),
  updateCopyMetadata: vi.fn(),
}))
const versionApi = vi.hoisted(() => ({ detail: vi.fn() }))
const messages = vi.hoisted(() => ({ warning: vi.fn(), success: vi.fn(), error: vi.fn() }))
const prompt = vi.hoisted(() => vi.fn())
const navigation = vi.hoisted(() => ({ push: vi.fn(), replace: vi.fn(), route: null as any }))
vi.mock('vue-router', () => ({ useRoute: () => navigation.route, useRouter: () => navigation }))
vi.mock('@/api/product/film', () => ({ filmModelApi: api, filmVersionApi: versionApi }))
vi.mock('@/api/system/attachment', () => ({
  attachmentApi: { downloadUrl: (id: number) => `/attachment/${id}`, upload: vi.fn() },
}))
vi.mock('element-plus', async (original) => ({
  ...(await original<typeof import('element-plus')>()),
  ElMessage: messages,
  ElMessageBox: { prompt },
}))
vi.mock('@/views/product/film/model/films/components/FilmFormDialog.vue', () => ({
  default: { template: '<div />' },
}))
const drawer = {
  props: ['modelValue'],
  emits: ['open'],
  template: '<aside v-if="modelValue"><slot /></aside>',
  mounted() {
    if (this.modelValue) this.$emit('open')
  },
}
const dialog = {
  props: ['modelValue'],
  template: '<aside v-if="modelValue"><slot /><slot name="footer" /></aside>',
}
const global = {
  directives: { loading: {}, hasPermi: {} },
  stubs: { ElDrawer: drawer, ElDialog: dialog },
}
const film = {
  filmId: 1,
  filmNo: 'FL1',
  kind: 'LEAF',
  status: 'ACTIVE',
  designFileId: 101,
  subtreeStyleCount: 2,
  openRequestCount: 1,
  copyCount: 1,
}
const pending = [
  { copyId: 11, copyNo: 'FC11', filmId: 1, requestId: 1, requestNo: 'BR1', status: 'REQUESTED', revision: 0 },
  { copyId: 12, copyNo: 'FC12', filmId: 1, requestId: 1, status: 'REQUESTED', revision: 0 },
]
beforeEach(() => {
  vi.clearAllMocks()
  navigation.route = reactive({ path: '/engineering/film-model-copies', query: {} as Record<string, string> })
  navigation.replace.mockImplementation(async (target: any) => { navigation.route.query = target.query })
  api.films.mockResolvedValue({ data: { records: [film], total: 1 } })
  api.filmDetail.mockResolvedValue({
    data: {
      ...film,
      copies: [...pending, { copyId: 13, copyNo: 'FC13', filmId: 1, status: 'AVAILABLE', revision: 1 }],
      requests: [
        { requestId: 1, requestNo: 'BR1', quantity: 2, status: 'PENDING' },
        { requestId: 2, requestNo: 'BR2', quantity: 1, status: 'PENDING' },
      ],
      styles: [],
    },
  })
  api.pendingCopies.mockResolvedValue({ data: { copies: pending } })
  api.issue.mockResolvedValue({ data: { copyIds: [11, 12] } })
  api.issueVersion.mockResolvedValue({ data: { copyIds: [31] } })
  api.versionsByFilm.mockResolvedValue({ data: [] })
  versionApi.detail.mockResolvedValue({ data: { content: { styles: [] } } })
  api.receive.mockResolvedValue({ data: {} })
  api.copyAction.mockResolvedValue({ data: {} })
  api.updateCopyMetadata.mockResolvedValue({ data: {} })
  api.copies.mockResolvedValue({
    data: {
      records: [
        { copyId: 11, copyNo: 'FC11', filmId: 1, requestId: 1, requestNo: 'BR1', status: 'REQUESTED', revision: 0 },
        { copyId: 13, copyNo: 'FC13', filmId: 1, status: 'AVAILABLE', revision: 1 },
        { copyId: 14, copyNo: 'FC14', status: 'CANCELLED', revision: 1 },
      ],
      total: 3,
    },
  })
  api.copyTimeline.mockResolvedValue({
    data: {
      copyId: 13, filmId: 1, revision: 1, styleIds: [11], contentSnapshot: { styles: [{ styleId: 11, styleNo: 'ST11' }] },
      copyNo: 'FC13',
      status: 'AVAILABLE',
      location: '柜A',
      receivedTime: '2026-12-03 23:00',
      request: { requestNo: 'BR1' },
      parent: { copyId: 1, copyNo: '母片FC1' },
      children: [{ copyId: 20, copyNo: '子片FC20' }],
      events: [
        {
          eventId: 1,
          action: 'REQUEST',
          afterStatus: 'REQUESTED',
          operator: '甲',
          reason: '申请两张',
          time: '10:00',
        },
        {
          eventId: 2,
          action: 'RECEIVE',
          beforeStatus: 'REQUESTED',
          afterStatus: 'AVAILABLE',
          operator: '乙',
          reason: '已收实物',
          time: '11:00',
        },
      ],
    },
  })
  prompt.mockResolvedValue({ value: '不再需要' })
})
describe('菲林片从申请开始管理', () => {
  it('档案页只保留档案维护与跳转，不再提供实物写入口', async () => {
    const wrapper = mount(Films, { global })
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    expect(state.openIssue).toBeUndefined()
    expect(state.openReceive).toBeUndefined()
    expect(state.openSplit).toBeUndefined()
    const labels = wrapper.findAll('button').map(button => button.text())
    for (const label of ['出片', '回片', '拆片', '申请出片']) expect(labels).not.toContain(label)
    expect(labels).toContain('新建档案')
    expect(labels).toContain('编辑')
    wrapper.unmount()
  })
  it('申请出片预选当前档案，搜索和翻页由后端分页获取', async () => {
    navigation.route.query = { filmId: '9', filmNo: 'FL9' }
    api.filmDetail.mockResolvedValueOnce({ data: { ...film, filmId: 9, filmNo: 'FL9' } })
    const wrapper = mount(Copies, { global })
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    await state.openIssue()
    await flushPromises()
    expect(state.issueForm.filmId).toBe(9)
    expect(state.issueOptions.map((item: any) => item.filmId)).toContain(9)
    state.searchIssueFilms('FL9')
    await flushPromises()
    expect(api.films).toHaveBeenLastCalledWith({ keyword: 'FL9', pageNum: 1, pageSize: 20 })
    await state.loadIssueFilms(2)
    expect(api.films).toHaveBeenLastCalledWith({ keyword: 'FL9', pageNum: 2, pageSize: 20 })
    await state.saveIssue()
    expect(api.issue).toHaveBeenCalledWith(9, expect.objectContaining({ quantity: 1 }))
    wrapper.unmount()
  })
  it('按版本出片：先读版本列表与版本样式，只提交版本内所选样式', async () => {
    const wrapper = mount(Copies, { global })
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    api.versionsByFilm.mockResolvedValue({ data: [{ versionId: 7, versionNo: 3, status: 'PUBLISHED', productId: 1 }] })
    versionApi.detail.mockResolvedValue({
      data: { content: { styles: [{ styleId: 11, styleNo: 'ST11', name: '正面' }, { styleId: 12, styleNo: 'ST12', name: '背面' }] } },
    })
    await state.openIssue(film)
    await flushPromises()
    expect(api.versionsByFilm).toHaveBeenCalledWith(1)
    expect(state.issueVersions.map((row: any) => row.versionId)).toEqual([7])
    state.issueForm.versionId = 7
    await state.selectIssueVersion(7)
    await flushPromises()
    expect(versionApi.detail).toHaveBeenCalledWith(1, 7)
    expect(state.issueForm.styleIds).toEqual([11, 12])
    await state.saveIssue()
    expect(api.issueVersion).toHaveBeenCalledWith(1, 7, expect.objectContaining({ styleIds: [11, 12], quantity: 1 }))
    expect(api.issue).not.toHaveBeenCalled()
    wrapper.unmount()
  })
  it('片行回片自动定位申请并勾选本片，读取失败不能提交', async () => {
    const wrapper = mount(Copies, { global })
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    await state.openReceive(pending[0])
    expect(api.pendingCopies).toHaveBeenLastCalledWith(1, 1)
    expect(state.receiveForm.copies.map((item: any) => item.selected)).toEqual([true, false])
    expect(api.filmDetail).not.toHaveBeenCalled()
    state.receiveForm.copies[0].size = '300*400'
    await state.saveReceive()
    expect(api.receive.mock.calls[0][2].copies.map((item: any) => item.copyId)).toEqual([11])
    expect(api.receive.mock.calls[0][2].copies[0].size).toBe('300*400')
    api.pendingCopies.mockRejectedValueOnce(new Error('读取失败'))
    await state.openReceive(pending[0])
    await state.saveReceive()
    expect(api.receive).toHaveBeenCalledTimes(1)
    expect(state.receiveError).toBe('读取失败')
    wrapper.unmount()
  })
  it('资料编辑读取新版本，原因必填，响应丢失后复用请求号重试', async () => {
    const wrapper = mount(Copies, { global })
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    await state.openEditCopy({ copyId: 13, revision: 0 })
    expect(state.editForm.expectedRevision).toBe(1)
    await state.saveEditCopy()
    expect(api.updateCopyMetadata).not.toHaveBeenCalled()
    state.editForm.location = ' 柜B '
    state.editForm.size = '200*300'
    state.editForm.material = 'PET'
    state.editForm.thicknessMm = 0.188
    state.editForm.reason = ' 核对实物 '
    api.updateCopyMetadata.mockRejectedValueOnce(new Error('响应丢失'))
    await state.saveEditCopy()
    await state.saveEditCopy()
    const body = api.updateCopyMetadata.mock.calls[0][1]
    expect(body).toMatchObject({ location: '柜B', size: '200*300', material: 'PET', thicknessMm: 0.188, reason: '核对实物', expectedRevision: 1 })
    for (const field of ['copyNo', 'status', 'filmId', 'requestId', 'contentSnapshot']) expect(body).not.toHaveProperty(field)
    expect(api.updateCopyMetadata.mock.calls[1][1].operationId).toBe(body.operationId)
    expect(state.editVisible).toBe(false)
    wrapper.unmount()
  })
  it('资料编辑关闭后忽略旧响应，终态或申请中的片不允许维护', async () => {
    const wrapper = mount(Copies, { global })
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    for (const status of ['REQUESTED', 'CANCELLED', 'DESTROYED']) expect(state.canEditCopy({ status })).toBe(false)
    let resolveOld: any
    api.copyTimeline.mockImplementationOnce(() => new Promise(resolve => { resolveOld = resolve }))
    const old = state.openEditCopy({ copyId: 13 })
    state.editVisible = false
    await flushPromises()
    resolveOld({ data: { copyId: 13, status: 'AVAILABLE', location: '旧资料' } })
    await old
    expect(state.editForm.location).toBe('')
    api.copyTimeline.mockResolvedValueOnce({ data: { copyId: 13, status: 'DESTROYED' } })
    await state.openEditCopy({ copyId: 13 })
    state.editForm.reason = '修改'
    await state.saveEditCopy()
    expect(api.updateCopyMetadata).not.toHaveBeenCalled()
    expect(state.editError).toContain('未销毁')
    wrapper.unmount()
  })
  it('拆片固定当前母片且只列出剩余覆盖，失败重试不重复上传设计图', async () => {
    api.copyTimeline.mockResolvedValueOnce({ data: {
      copyId: 13, status: 'REMAINING', revision: 2, styleIds: [12],
      contentSnapshot: { styles: [{ styleId: 11, styleNo: 'ST11' }, { styleId: 12, styleNo: 'ST12' }] },
    } })
    vi.mocked(attachmentApi.upload).mockResolvedValue({ data: 501 } as any)
    api.split.mockRejectedValueOnce(new Error('响应丢失')).mockResolvedValueOnce({ data: {} })
    const wrapper = mount(Copies, { global })
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    await state.openSplit({ filmId: 1, copyId: 13, copyNo: 'FC13' })
    expect(state.splitForm.copyId).toBe(13)
    expect(state.assignableStyles(0).map((row: any) => row.styleId)).toEqual([12])
    state.splitForm.children[0].file = new File(['design'], 'child.png', { type: 'image/png' })
    state.splitForm.children[0].styleIds = [12]
    await state.saveSplit()
    await state.saveSplit()
    expect(attachmentApi.upload).toHaveBeenCalledTimes(1)
    expect(api.split).toHaveBeenCalledWith(1, 13, expect.objectContaining({ expectedRevision: 2, children: [{ name: undefined, designFileId: 501, styleIds: [12] }] }))
    expect(api.split.mock.calls[1][2].operationId).toBe(api.split.mock.calls[0][2].operationId)
    wrapper.unmount()
  })
  it('履历显示四项资料变化及清空值，不把资料维护显示成状态转换', async () => {
    api.copyTimeline.mockResolvedValue({ data: { copyId: 13, copyNo: 'FC13', status: 'AVAILABLE', events: [{
      eventId: 1, action: 'UPDATE_INFO', beforeStatus: 'AVAILABLE', afterStatus: 'AVAILABLE', reason: '实物订正', operator: '甲',
      snapshot: { before: { location: '柜A', size: '100', material: 'PET', thicknessMm: 0.125 }, after: { location: '柜B', size: '', material: null, thicknessMm: 0.188 } },
    }] } })
    const wrapper = mount(Timeline, { props: { modelValue: true, copyId: 13 }, global })
    await flushPromises()
    expect(wrapper.text()).toContain('资料维护')
    expect(wrapper.text()).toContain('柜A → 柜B')
    expect(wrapper.text()).toContain('PET → 未填写')
    expect(wrapper.text()).toContain('100 → 未填写')
    expect(wrapper.text()).toContain('0.125 → 0.188')
    expect(wrapper.text()).not.toContain('可用 → 可用')
    wrapper.unmount()
  })
  it('菲林片数点击跳转到片列表，零条也能带档案条件跳转', async () => {
    const wrapper = mount(Films, { global })
    await flushPromises()
    expect(wrapper.text()).toContain('菲林片数')
    const state = (wrapper.vm as any).$.setupState
    state.openCopies({ ...film, copyCount: 0 })
    expect(navigation.push).toHaveBeenCalledWith({
      path: '/engineering/film-model-copies', query: { filmId: '1', filmNo: 'FL1' },
    })
    wrapper.unmount()
  })
  it('档案定向跳转精确筛选，翻页保留条件，切换档案清空旧条件，重置可返回全部', async () => {
    navigation.route.query = { filmId: '1', filmNo: 'FL1' }
    const wrapper = mount(Copies, { global })
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    expect(api.copies).toHaveBeenLastCalledWith(expect.objectContaining({ filmId: 1, pageNum: 1, status: undefined, keyword: undefined }))
    expect(wrapper.text()).toContain('FL1')
    state.pageNum = 2
    await state.load()
    expect(api.copies).toHaveBeenLastCalledWith(expect.objectContaining({ filmId: 1, pageNum: 2 }))
    state.keyword = '旧条件'; state.status = 'AVAILABLE'
    navigation.route.query = { filmId: '9', filmNo: 'FL9' }
    await flushPromises()
    expect(api.copies).toHaveBeenLastCalledWith(expect.objectContaining({ filmId: 9, pageNum: 1, status: undefined, keyword: undefined }))
    expect(wrapper.text()).toContain('FL9')
    state.reset()
    await flushPromises()
    expect(navigation.replace).toHaveBeenCalledWith({ path: '/engineering/film-model-copies', query: {} })
    expect(api.copies).toHaveBeenLastCalledWith(expect.objectContaining({ filmId: undefined, pageNum: 1 }))
    wrapper.unmount()
  })
  it('切换档案后旧片列表响应不能覆盖新档案', async () => {
    let resolveOld: any
    api.copies.mockImplementationOnce(() => new Promise(resolve => { resolveOld = resolve }))
    navigation.route.query = { filmId: '1', filmNo: 'FL1' }
    const wrapper = mount(Copies, { global })
    await flushPromises()
    api.copies.mockResolvedValueOnce({ data: { records: [{ copyId: 90, copyNo: '新档案片' }], total: 1 } })
    navigation.route.query = { filmId: '9', filmNo: 'FL9' }
    await flushPromises()
    resolveOld({ data: { records: [{ copyId: 10, copyNo: '旧档案片' }], total: 5 } })
    await flushPromises()
    expect(wrapper.text()).toContain('新档案片')
    expect(wrapper.text()).not.toContain('旧档案片')
    expect((wrapper.vm as any).$.setupState.total).toBe(1)
    wrapper.unmount()
  })
  it('缓存页面重新进入同一档案时刷新列表并清除旧搜索条件', async () => {
    navigation.route.query = { filmId: '1', filmNo: 'FL1' }
    const visible = ref(true)
    const host = defineComponent({ setup: () => () => h(KeepAlive, null, { default: () => visible.value ? h(Copies) : h('div') }) })
    const wrapper = mount(host, { global })
    await flushPromises()
    const state = (wrapper.findComponent(Copies).vm as any).$.setupState
    state.keyword = '旧条件'; state.status = 'AVAILABLE'; state.pageNum = 3
    visible.value = false
    await flushPromises()
    navigation.route.path = '/engineering/film-model-records'
    await flushPromises()
    const calls = api.copies.mock.calls.length
    navigation.route.path = '/engineering/film-model-copies'
    visible.value = true
    await flushPromises()
    expect(api.copies.mock.calls.length).toBe(calls + 1)
    expect(api.copies).toHaveBeenLastCalledWith(expect.objectContaining({ filmId: 1, pageNum: 1, keyword: undefined, status: undefined }))
    wrapper.unmount()
  })
  it('申请失败重试复用请求号，重新打开的新申请使用新号', async () => {
    const wrapper = mount(Copies, { global })
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    state.openIssue(film)
    state.issueForm.quantity = 3
    api.issue.mockRejectedValueOnce(new Error('响应丢失'))
    await state.saveIssue()
    await state.saveIssue()
    expect(api.issue.mock.calls[0][1].operationId).toBe(api.issue.mock.calls[1][1].operationId)
    expect(api.issue.mock.calls[1][1].quantity).toBe(3)
    state.openIssue(film)
    state.issueForm.quantity = 3
    await state.saveIssue()
    expect(api.issue.mock.calls[2][1].operationId).not.toBe(api.issue.mock.calls[0][1].operationId)
    wrapper.unmount()
  })
  it('回片勾选已有固定片号，只提交选中片的ID与版本', async () => {
    const wrapper = mount(Copies, { global })
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    await state.openReceive({ ...film, ...pending[0] })
    state.receiveForm.requestId = 1
    await state.loadPendingCopies()
    state.receiveForm.copies[0].selected = true
    state.receiveForm.copies[0].location = '柜A'
    state.receiveForm.copies[0].size = '300*400'
    await state.saveReceive()
    expect(api.receive).toHaveBeenCalledWith(
      1,
      1,
      expect.objectContaining({
        operationId: expect.any(String),
        copies: [
          expect.objectContaining({
            copyId: 11,
            copyNo: 'FC11',
            expectedRevision: 0,
            location: '柜A',
            size: '300*400',
          }),
        ],
      })
    )
    wrapper.unmount()
  })
  it('回片尺寸必填：未填宽高不提交并提示统一文案', async () => {
    const wrapper = mount(Copies, { global })
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    await state.openReceive({ ...film, ...pending[0] })
    state.receiveForm.requestId = 1
    await state.loadPendingCopies()
    state.receiveForm.copies[0].selected = true
    state.receiveForm.copies[0].location = '柜A'
    await state.saveReceive()
    expect(api.receive).not.toHaveBeenCalled()
    expect(messages.warning).toHaveBeenCalledWith(FILM_SIZE_REQUIRED_MESSAGE)
    wrapper.unmount()
  })
  it('没有勾选实际回片时不提交；申请中的片不进入拆片候选', async () => {
    const wrapper = mount(Copies, { global })
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    await state.openReceive({ ...film, ...pending[0] })
    state.receiveForm.requestId = 1
    await state.loadPendingCopies()
    state.receiveForm.copies.forEach((copy: any) => { copy.selected = false })
    await state.saveReceive()
    await state.openSplit({ ...film, copyId: 13 })
    expect(api.receive).not.toHaveBeenCalled()
    expect(messages.warning).toHaveBeenCalled()
    expect(state.splittableCopies.map((row: any) => row.copyId)).toEqual([13])
    wrapper.unmount()
  })
  it('切换申请后旧响应不能覆盖新的待回片列表', async () => {
    const wrapper = mount(Copies, { global })
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    await state.openReceive({ ...film, ...pending[0] })
    let resolveOld: any
    api.pendingCopies.mockImplementationOnce(
      () =>
        new Promise((resolve) => {
          resolveOld = resolve
        })
    )
    state.receiveForm.requestId = 1
    const old = state.loadPendingCopies()
    api.pendingCopies.mockResolvedValueOnce({
      data: { copies: [{ copyId: 22, copyNo: 'FC22', revision: 0 }] },
    })
    state.receiveForm.requestId = 2
    await state.loadPendingCopies()
    resolveOld({ data: { copies: pending } })
    await old
    expect(state.receiveForm.copies.map((row: any) => row.copyId)).toEqual([22])
    wrapper.unmount()
  })
  it('关闭回片弹窗后晚到响应不回填', async () => {
    const wrapper = mount(Copies, { global })
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    await state.openReceive({ ...film, ...pending[0] })
    let resolveOld: any
    api.pendingCopies.mockImplementationOnce(
      () =>
        new Promise((resolve) => {
          resolveOld = resolve
        })
    )
    state.receiveForm.requestId = 1
    const old = state.loadPendingCopies()
    state.receiveVisible = false
    await flushPromises()
    resolveOld({ data: { copies: pending } })
    await old
    expect(state.receiveForm.copies).toEqual([])
    wrapper.unmount()
  })
  it('菲林片列表按状态给出取消/封存/销毁入口', async () => {
    const wrapper = mount(Copies, { global })
    await flushPromises()
    const rows = wrapper.findAll('.el-table__body tbody tr')
    expect(rows[0].text()).toContain('待出片')
    expect(rows[0].text()).toContain('取消申请')
    expect(rows[0].text()).not.toContain('封存')
    expect(rows[1].text()).toContain('封存')
    expect(rows[1].text()).toContain('销毁')
    expect(rows[2].text()).not.toContain('取消申请')
    expect(rows[2].text()).toContain('完整履历')
    wrapper.unmount()
  })
  it('取消申请提交原因和版本，失败重试复用操作号', async () => {
    const wrapper = mount(Copies, { global })
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    api.copyAction.mockRejectedValueOnce(new Error('响应丢失'))
    await state.changeState({ copyId: 11, revision: 0 }, 'CANCEL')
    await state.changeState({ copyId: 11, revision: 0 }, 'CANCEL')
    expect(api.copyAction.mock.calls[0][1]).toMatchObject({
      action: 'CANCEL',
      expectedRevision: 0,
      reason: '不再需要',
    })
    expect(api.copyAction.mock.calls[0][1].operationId).toBe(
      api.copyAction.mock.calls[1][1].operationId
    )
    prompt.mockRejectedValueOnce('cancel')
    await state.changeState({ copyId: 13, revision: 1 }, 'ARCHIVE')
    expect(api.copyAction).toHaveBeenCalledTimes(2)
    wrapper.unmount()
  })
  it('履历展示申请到回片的状态变化并可跳转母子片', async () => {
    const wrapper = mount(Timeline, { props: { modelValue: true, copyId: 13 }, global })
    await flushPromises()
    expect(wrapper.text()).toContain('申请建片')
    expect(wrapper.text()).toContain('确认回片')
    expect(wrapper.text()).toContain('待出片 → 可用')
    await wrapper
      .findAll('button')
      .find((button) => button.text() === '母片FC1')!
      .trigger('click')
    expect(wrapper.emitted('navigate')?.[0]).toEqual([1])
    wrapper.unmount()
  })
  it('历史快照缺失与无历史流水明确显示，不拼造过去', async () => {
    api.copyTimeline.mockResolvedValue({
      data: {
        copyId: 11,
        copyNo: 'OLD11',
        status: 'REQUESTED',
        legacySnapshotMissing: true,
        events: [],
      },
    })
    const wrapper = mount(Timeline, { props: { modelValue: true, copyId: 11 }, global })
    await flushPromises()
    expect(wrapper.text()).toContain('历史记录没有保存原内容快照')
    expect(wrapper.text()).toContain('旧记录未保存完整历史')
    wrapper.unmount()
  })
  it('切换片号时履历旧响应不能覆盖新片', async () => {
    let resolveOld: any
    api.copyTimeline.mockImplementationOnce(
      () =>
        new Promise((resolve) => {
          resolveOld = resolve
        })
    )
    const wrapper = mount(Timeline, { props: { modelValue: true, copyId: 11 }, global })
    await flushPromises()
    api.copyTimeline.mockResolvedValueOnce({
      data: { copyId: 22, copyNo: 'FC22', status: 'AVAILABLE', events: [] },
    })
    await wrapper.setProps({ copyId: 22 })
    await flushPromises()
    resolveOld({ data: { copyId: 11, copyNo: 'OLD11', events: [] } })
    await flushPromises()
    expect(wrapper.text()).toContain('FC22')
    expect(wrapper.text()).not.toContain('OLD11')
    wrapper.unmount()
  })
})
