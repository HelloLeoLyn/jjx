import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import Films from '@/views/product/film/model/films/index.vue'
import Copies from '@/views/product/film/model/copies/index.vue'
import Timeline from '../FilmCopyTimeline.vue'

const api = vi.hoisted(() => ({
  films: vi.fn(),
  copies: vi.fn(),
  filmDetail: vi.fn(),
  pendingCopies: vi.fn(),
  issue: vi.fn(),
  receive: vi.fn(),
  split: vi.fn(),
  copyTimeline: vi.fn(),
  copyAction: vi.fn(),
}))
const messages = vi.hoisted(() => ({ warning: vi.fn(), success: vi.fn(), error: vi.fn() }))
const prompt = vi.hoisted(() => vi.fn())
vi.mock('@/api/product/film', () => ({ filmModelApi: api }))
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
  { copyId: 11, copyNo: 'FC11', status: 'REQUESTED', revision: 0 },
  { copyId: 12, copyNo: 'FC12', status: 'REQUESTED', revision: 0 },
]
beforeEach(() => {
  vi.clearAllMocks()
  api.films.mockResolvedValue({ data: { records: [film], total: 1 } })
  api.filmDetail.mockResolvedValue({
    data: {
      ...film,
      copies: [...pending, { copyId: 13, copyNo: 'FC13', status: 'AVAILABLE', revision: 1 }],
      requests: [
        { requestId: 1, requestNo: 'BR1', quantity: 2, status: 'PENDING' },
        { requestId: 2, requestNo: 'BR2', quantity: 1, status: 'PENDING' },
      ],
      styles: [],
    },
  })
  api.pendingCopies.mockResolvedValue({ data: { copies: pending } })
  api.issue.mockResolvedValue({ data: { copyIds: [11, 12] } })
  api.receive.mockResolvedValue({ data: {} })
  api.copyAction.mockResolvedValue({ data: {} })
  api.copies.mockResolvedValue({
    data: {
      records: [
        { copyId: 11, copyNo: 'FC11', status: 'REQUESTED', revision: 0 },
        { copyId: 13, copyNo: 'FC13', status: 'AVAILABLE', revision: 1 },
        { copyId: 14, copyNo: 'FC14', status: 'CANCELLED', revision: 1 },
      ],
      total: 3,
    },
  })
  api.copyTimeline.mockResolvedValue({
    data: {
      copyId: 13,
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
  it('申请失败重试复用请求号，重新打开的新申请使用新号', async () => {
    const wrapper = mount(Films, { global })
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
    const wrapper = mount(Films, { global })
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    await state.openReceive(film)
    state.receiveForm.requestId = 1
    await state.loadPendingCopies()
    state.receiveForm.copies[0].selected = true
    state.receiveForm.copies[0].location = '柜A'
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
          }),
        ],
      })
    )
    wrapper.unmount()
  })
  it('没有勾选实际回片时不提交；申请中的片不进入拆片候选', async () => {
    const wrapper = mount(Films, { global })
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    await state.openReceive(film)
    state.receiveForm.requestId = 1
    await state.loadPendingCopies()
    await state.saveReceive()
    expect(api.receive).not.toHaveBeenCalled()
    expect(messages.warning).toHaveBeenCalled()
    expect(state.splittableCopies.map((row: any) => row.copyId)).toEqual([13])
    wrapper.unmount()
  })
  it('切换申请后旧响应不能覆盖新的待回片列表', async () => {
    const wrapper = mount(Films, { global })
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    await state.openReceive(film)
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
    const wrapper = mount(Films, { global })
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    await state.openReceive(film)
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
    expect(rows[0].text()).toContain('申请中')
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
    expect(wrapper.text()).toContain('申请中 → 可用')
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
