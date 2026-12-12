import { beforeEach, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import DrawingTaskPage from '../index.vue'
import { drawingTaskApi } from '@/api/sales/drawingTask'
import { ElMessage, ElMessageBox } from 'element-plus'

vi.mock('@/api/sales/drawingTask', () => ({
  drawingTaskApi: {
    page: vi.fn(),
    complete: vi.fn(),
    withdraw: vi.fn(),
    urge: vi.fn(),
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
}))
vi.mock('@/api/system/attachment', () => ({
  attachmentApi: { downloadUrl: (id: number) => `/api/system/attachment/download/${id}` },
}))

const task = (over: Record<string, unknown> = {}) => ({
  id: 9,
  orderId: 1,
  orderItemId: 11,
  orderNo: 'SO-1',
  productId: 100,
  productCode: 'P100',
  productName: '产品100',
  specVersionId: 7,
  specVersionNo: 'V1.0',
  confirmationRecordId: 3,
  customerVersion: 'A',
  changeDescription: '加宽 1mm',
  historyRecordId: null,
  historyLabel: null,
  expectDate: '2026-12-20',
  status: 'PENDING',
  attachmentId: null,
  urgeCount: 0,
  lastUrgeTime: null,
  closeReason: null,
  reopenFromTaskId: null,
  completeBy: null,
  completeTime: null,
  createBy: '销售',
  createTime: '2026-12-12T09:00:00',
  ...over,
})

async function render(records = [task()]) {
  vi.mocked(drawingTaskApi.page).mockResolvedValue({
    data: { records, total: records.length, pageNum: 1, pageSize: 20 },
  } as any)
  const wrapper = mount(DrawingTaskPage, {
    global: {
      stubs: { Pagination: true },
      directives: { loading: { mounted() {} } },
    },
  })
  await flushPromises()
  return wrapper
}

beforeEach(() => vi.clearAllMocks())

it('待出图任务展示上传、催办与撤回动作并带出任务事实', async () => {
  const w = await render()
  const text = w.text()
  expect(text).toContain('SO-1')
  expect(text).toContain('P100')
  expect(text).toContain('V1.0')
  expect(text).toContain('加宽 1mm')
  expect(text).toContain('2026-12-20')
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
  expect(drawingTaskApi.complete).not.toHaveBeenCalled()
  expect(warning).toHaveBeenCalledWith('请先上传工厂确认图')

  w.vm.onUploaded(50)
  vi.mocked(drawingTaskApi.complete).mockResolvedValue({ data: task({ status: 'DONE', attachmentId: 50 }) } as any)
  await w.vm.submitComplete()
  expect(drawingTaskApi.complete).toHaveBeenCalledWith(9, 50)
  expect(success).toHaveBeenCalled()
  expect(w.vm.completeVisible).toBe(false)
  w.unmount()
})

it('后端把任务置失效时提示原因并刷新，不当作完成', async () => {
  const warning = vi.spyOn(ElMessage, 'warning').mockImplementation(() => ({}) as any)
  const w = await render()
  w.vm.openComplete(w.vm.rows[0])
  w.vm.onUploaded(50)
  vi.mocked(drawingTaskApi.complete).mockResolvedValue({
    data: task({ status: 'INVALID', closeReason: '工程基准已变化，出图任务失效' }),
  } as any)
  await w.vm.submitComplete()
  expect(warning).toHaveBeenCalledWith('工程基准已变化，出图任务失效')
  expect(drawingTaskApi.page).toHaveBeenCalledTimes(2)
  w.unmount()
})

it('已出图任务显示查看图片与重开，不再显示完成动作', async () => {
  const w = await render([task({ status: 'DONE', attachmentId: 50 })])
  const text = w.text()
  expect(text).toContain('已出图')
  expect(text).toContain('查看图片')
  expect(text).toContain('重开')
  expect(text).not.toContain('上传并完成')
  w.unmount()
})

it('撤回必须填写原因并调用后端；重开按原任务发起', async () => {
  const prompt = vi.spyOn(ElMessageBox, 'prompt').mockResolvedValue({ value: '客户暂停出图' } as any)
  const confirm = vi.spyOn(ElMessageBox, 'confirm').mockResolvedValue('confirm' as any)
  const success = vi.spyOn(ElMessage, 'success').mockImplementation(() => ({}) as any)
  vi.mocked(drawingTaskApi.withdraw).mockResolvedValue({ data: task({ status: 'WITHDRAWN' }) } as any)
  vi.mocked(drawingTaskApi.reopen).mockResolvedValue({ data: task({ id: 10 }) } as any)

  const w = await render()
  await w.vm.doWithdraw(w.vm.rows[0])
  expect(prompt).toHaveBeenCalled()
  expect(drawingTaskApi.withdraw).toHaveBeenCalledWith(9, '客户暂停出图')

  await w.vm.doReopen(w.vm.rows[0])
  expect(confirm).toHaveBeenCalled()
  expect(drawingTaskApi.reopen).toHaveBeenCalledWith(9)
  expect(success).toHaveBeenCalled()
  w.unmount()
})

it('无完成/催办权限时不显示对应动作', async () => {
  state.permissions['sales:order:confirmation:drawing:edit'] = false
  state.permissions['sales:order:confirmation:drawing:manage'] = false
  const w = await render()
  // 权限由后端再次校验；这里只确认页面入口按权限收起，不靠隐藏按钮当安全边界。
  expect(w.vm.canEdit).toBe(false)
  expect(w.vm.canManage).toBe(false)
  const buttons = w.findAll('button').map((button) => button.text())
  expect(buttons).not.toContain('上传并完成')
  expect(buttons).not.toContain('催办')
  expect(buttons).not.toContain('撤回')
  state.permissions = {}
  w.unmount()
})
