import { beforeEach, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import WorkItemPage from '../index.vue'
import { workItemApi } from '@/api/engineering/workItem'
import { ElMessage, ElMessageBox } from 'element-plus'

vi.mock('@/api/engineering/workItem', () => ({
  workItemApi: {
    page: vi.fn(),
    detail: vi.fn(),
    complete: vi.fn(),
    withdraw: vi.fn(),
    urge: vi.fn(),
    reassign: vi.fn(),
    reopen: vi.fn(),
    initiate: vi.fn(),
  },
}))
const state = vi.hoisted(() => ({ permissions: {} as Record<string, boolean> }))
vi.mock('@/store/modules/user', () => ({
  useUserStore: () => ({ hasPermission: (perm: string) => state.permissions[perm] !== false }),
}))
vi.mock('vue-router', async (importOriginal) => ({
  ...(await importOriginal<typeof import('vue-router')>()),
  useRouter: () => ({ push: vi.fn() }),
  useRoute: () => ({ query: {} }),
}))
vi.mock('@/api/system/attachment', () => ({
  attachmentApi: { downloadUrl: (id: number) => `/api/system/attachment/download/${id}` },
}))

const task = (over: Record<string, unknown> = {}) => ({
  id: 9,
  type: 'DRAWING',
  status: 'PENDING',
  productId: 100,
  productCode: 'P100',
  productName: '产品100',
  orderId: 1,
  orderNo: 'SO-1',
  orderItemId: 11,
  groupKey: 'CAT:5',
  assigneeId: null,
  assigneeName: null,
  priority: 'NORMAL',
  expectDate: '2026-12-20',
  specVersionId: 7,
  specVersionNo: 'V1.0',
  attachmentId: null,
  urgeCount: 0,
  lastUrgeTime: null,
  closeReason: null,
  reopenFromId: null,
  completeBy: null,
  completeTime: null,
  createBy: '销售',
  createTime: '2026-12-12T09:00:00',
  overdue: false,
  demandCount: 1,
  demands: [],
  ...over,
})

async function render(records = [task()]) {
  vi.mocked(workItemApi.page).mockResolvedValue({
    data: { records, total: records.length, pageNum: 1, pageSize: 20 },
  } as any)
  const wrapper = mount(WorkItemPage, {
    global: {
      stubs: { Pagination: true, UserSelect: true, AttachmentUploader: true },
      directives: { loading: { mounted() {} } },
    },
  })
  await flushPromises()
  return wrapper
}

beforeEach(() => vi.clearAllMocks())

it('规范准备任务展示产品级任务、组队列与去制定规范入口', async () => {
  const w = await render([
    task({ type: 'SPEC_PREP', orderItemId: null, orderNo: null, specVersionId: null, demandCount: 2, status: 'PENDING' }),
  ])
  const text = w.text()
  expect(text).toContain('规范准备')
  expect(text).toContain('P100')
  expect(text).toContain('组队列')
  expect(text).toContain('去制定规范')
  expect(text).not.toContain('上传并完成')
  w.unmount()
})

it('出图任务展示上传/催办/撤回动作并带出任务事实', async () => {
  const w = await render()
  const text = w.text()
  expect(text).toContain('工程出图')
  expect(text).toContain('SO-1')
  expect(text).toContain('V1.0')
  expect(text).toContain('上传并完成')
  expect(text).toContain('催办')
  expect(text).toContain('撤回')
  expect(w.vm.rows[0].orderItemId).toBe(11)
  w.unmount()
})

it('完成前必须有已上传的工厂确认图，完成后按返回状态提示', async () => {
  const warning = vi.spyOn(ElMessage, 'warning').mockImplementation(() => ({}) as any)
  const success = vi.spyOn(ElMessage, 'success').mockImplementation(() => ({}) as any)
  const w = await render()
  w.vm.openComplete(w.vm.rows[0])
  expect(w.vm.completeVisible).toBe(true)

  await w.vm.submitComplete()
  expect(workItemApi.complete).not.toHaveBeenCalled()
  expect(warning).toHaveBeenCalledWith('请先上传工厂确认图')

  w.vm.onUploaded(50)
  vi.mocked(workItemApi.complete).mockResolvedValue({ data: task({ status: 'DONE', attachmentId: 50 }) } as any)
  await w.vm.submitComplete()
  expect(workItemApi.complete).toHaveBeenCalledWith(9, 50)
  expect(success).toHaveBeenCalled()
  expect(w.vm.completeVisible).toBe(false)
  w.unmount()
})

it('后端把任务置失效时提示原因并刷新，不当作完成', async () => {
  const warning = vi.spyOn(ElMessage, 'warning').mockImplementation(() => ({}) as any)
  const w = await render()
  w.vm.openComplete(w.vm.rows[0])
  w.vm.onUploaded(50)
  vi.mocked(workItemApi.complete).mockResolvedValue({
    data: task({ status: 'INVALID', closeReason: '工程基准已变化，出图任务失效' }),
  } as any)
  await w.vm.submitComplete()
  expect(warning).toHaveBeenCalledWith('工程基准已变化，出图任务失效')
  expect(workItemApi.page).toHaveBeenCalledTimes(2)
  w.unmount()
})

it('已完成任务显示查看图片与重开，不再显示完成动作', async () => {
  const w = await render([task({ status: 'DONE', attachmentId: 50 })])
  const text = w.text()
  expect(text).toContain('已完成')
  expect(text).toContain('查看图片')
  expect(text).toContain('重开')
  expect(text).not.toContain('上传并完成')
  w.unmount()
})

it('撤回必须填写原因并调用后端；重开按原任务发起', async () => {
  const prompt = vi.spyOn(ElMessageBox, 'prompt').mockResolvedValue({ value: '客户暂停出图' } as any)
  const confirm = vi.spyOn(ElMessageBox, 'confirm').mockResolvedValue('confirm' as any)
  const success = vi.spyOn(ElMessage, 'success').mockImplementation(() => ({}) as any)
  vi.mocked(workItemApi.withdraw).mockResolvedValue({ data: task({ status: 'INVALID' }) } as any)
  vi.mocked(workItemApi.reopen).mockResolvedValue({ data: task({ id: 10 }) } as any)

  const w = await render()
  await w.vm.doWithdraw(w.vm.rows[0])
  expect(prompt).toHaveBeenCalled()
  expect(workItemApi.withdraw).toHaveBeenCalledWith(9, '客户暂停出图')

  await w.vm.doReopen(w.vm.rows[0])
  expect(confirm).toHaveBeenCalled()
  expect(workItemApi.reopen).toHaveBeenCalledWith(9)
  expect(success).toHaveBeenCalled()
  w.unmount()
})

it('改派选择责任人后调用后端并刷新', async () => {
  const success = vi.spyOn(ElMessage, 'success').mockImplementation(() => ({}) as any)
  vi.mocked(workItemApi.reassign).mockResolvedValue({ data: task({ assigneeId: 7, assigneeName: '责任人' }) } as any)
  const w = await render()
  w.vm.openReassign(w.vm.rows[0])
  w.vm.reassignUserId = 7
  await w.vm.submitReassign()
  expect(workItemApi.reassign).toHaveBeenCalledWith(9, 7)
  expect(success).toHaveBeenCalled()
  expect(w.vm.reassignVisible).toBe(false)
  w.unmount()
})

it('逾期筛选把 overdue 传给后端', async () => {
  const w = await render()
  w.vm.overdueOnly = true
  w.vm.handleSearch()
  await flushPromises()
  expect(workItemApi.page).toHaveBeenLastCalledWith(expect.objectContaining({ overdue: true, pageNum: 1 }))
  w.unmount()
})

it('无完成/管理权限时不显示对应动作', async () => {
  state.permissions['engineering:work-item:edit'] = false
  state.permissions['engineering:work-item:manage'] = false
  const w = await render()
  expect(w.vm.canEdit).toBe(false)
  expect(w.vm.canManage).toBe(false)
  const buttons = w.findAll('button').map((button) => button.text())
  expect(buttons).not.toContain('上传并完成')
  expect(buttons).not.toContain('催办')
  expect(buttons).not.toContain('撤回')
  state.permissions = {}
  w.unmount()
})
