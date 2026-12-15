import { beforeEach, expect, it, vi } from 'vitest'
import { flushPromises, shallowMount } from '@vue/test-utils'
import ValidationDialog from '../ValidationDialog.vue'
import { orderHandoverApi } from '@/api/sales/handover'
import { orderStatusApi } from '@/api/sales/orderStatus'
import { ElMessage } from 'element-plus'

vi.mock('@/api/sales/handover', () => ({
  orderHandoverApi: { preview: vi.fn(), engineers: vi.fn(async () => ({ data: [] })), save: vi.fn(), retrySamples: vi.fn(), retryWorkItems: vi.fn(), retryAsyncEvents: vi.fn() },
}))
vi.mock('@/api/sales/orderStatus', () => ({ orderStatusApi: { submitOrderReview: vi.fn(), resubmit: vi.fn() } }))

const preview = (over: Record<string, unknown> = {}) => ({
  order: {
    orderId: 1,
    orderNo: 'SO-1',
    customerId: 10,
    customerName: '客户',
    deliveryDate: '2026-12-30',
    orderStatus: 1,
    handoverNote: '交接说明',
    sampleCreateError: null,
    workItemDispatchError: null,
  },
  items: [
    {
      itemId: 11,
      productId: 100,
      productCode: 'P100',
      productName: '产品100',
      quantity: 10,
      unitPrice: 12,
      customerVersion: 'A',
      specVersionId: null,
      specVersionNo: null,
      specStatus: 'NEED_PREP',
      specStatusLabel: '需制定',
      needSample: 1,
      sampleSuggestion: 1,
      groupKey: 'CAT:5',
      assigneeId: null,
      assigneeName: null,
      expectDate: '2026-12-20',
    },
    {
      itemId: 12,
      productId: 101,
      productCode: 'P101',
      productName: '产品101',
      quantity: 5,
      unitPrice: 20,
      customerVersion: 'A',
      specVersionId: 9,
      specVersionNo: 'V1.0',
      specStatus: 'AVAILABLE',
      specStatusLabel: '已有可用',
      needSample: 0,
      sampleSuggestion: 0,
      groupKey: 'CAT:5',
      assigneeId: 7,
      assigneeName: '责任人',
      expectDate: '2026-12-20',
    },
  ],
  errors: [],
  summary: { specCount: 1, sampleCount: 1, failedCount: 0 },
  ...over,
})

async function render(data = preview(), mode: 'submit' | 'resubmit' = 'submit') {
  vi.mocked(orderHandoverApi.preview).mockResolvedValue({ data } as any)
  const w = shallowMount(ValidationDialog, {
    props: { modelValue: true, orderId: 1, orderNo: 'SO-1', mode },
    global: {
      stubs: {
        ElDialog: { template: '<div><slot /><slot name="footer" /></div>' },
        ElCard: true,
        ElAlert: true,
        ElTable: true,
        ElTableColumn: true,
        ElCheckbox: true,
        ElTag: true,
        ElInput: true,
        ElButton: true,
      },
    },
  })
  await flushPromises()
  return w
}

beforeEach(() => vi.clearAllMocks())

it('显示规范状态、承接组与派发摘要，不因工程资料置灰', async () => {
  const w = await render()
  expect(w.vm.rows).toHaveLength(2)
  expect(w.vm.rows[0].specStatusLabel).toBe('需制定')
  expect(w.vm.rows[0].assigneeName).toBeNull()
  expect(w.vm.sampleCount).toBe(1)
  expect(w.vm.preview?.summary?.specCount).toBe(1)
  expect(w.vm.preview?.errors).toHaveLength(0)
  w.unmount()
})

it('保存交接勾选并提交审核', async () => {
  const w = await render()
  vi.mocked(orderHandoverApi.save).mockResolvedValue({} as any)
  vi.mocked(orderStatusApi.submitOrderReview).mockResolvedValue({} as any)
  await w.vm.save(true)
  expect(orderHandoverApi.save).toHaveBeenCalledWith(1, {
    note: '交接说明',
    items: [
      { itemId: 11, needSample: 1, engineerId: null, engineerName: null },
      { itemId: 12, needSample: 0, engineerId: null, engineerName: null },
    ],
  })
  expect(orderStatusApi.submitOrderReview).toHaveBeenCalledWith(1)
  w.unmount()
})

it('重新提交模式保存交接后调用重新提交接口，不调用提交审核', async () => {
  const w = await render(preview(), 'resubmit')
  vi.mocked(orderHandoverApi.save).mockResolvedValue({} as any)
  vi.mocked(orderStatusApi.resubmit).mockResolvedValue({} as any)
  await w.vm.save(true)
  expect(orderHandoverApi.save).toHaveBeenCalledWith(1, {
    note: '交接说明',
    items: [
      { itemId: 11, needSample: 1, engineerId: null, engineerName: null },
      { itemId: 12, needSample: 0, engineerId: null, engineerName: null },
    ],
  })
  expect(orderStatusApi.resubmit).toHaveBeenCalledWith(1)
  expect(orderStatusApi.submitOrderReview).not.toHaveBeenCalled()
  w.unmount()
})

it('商务字段错误时只提示错误，不调用保存', async () => {
  const error = vi.spyOn(ElMessage, 'error').mockImplementation(() => ({}) as any)
  const w = await render(preview({ errors: ['客户未选择', '明细单价未填写'] }))
  await w.vm.save(true)
  expect(error).toHaveBeenCalledWith(expect.stringContaining('客户未选择'))
  expect(orderHandoverApi.save).not.toHaveBeenCalled()
  expect(orderStatusApi.submitOrderReview).not.toHaveBeenCalled()
  w.unmount()
})

it('打样生成失败时显示可重试并调用重试接口', async () => {
  const w = await render(
    preview({
      order: { ...preview().order, sampleCreateError: '样品单已存在' },
      summary: { specCount: 1, sampleCount: 0, failedCount: 1 },
    })
  )
  vi.mocked(orderHandoverApi.retrySamples).mockResolvedValue({ data: preview() } as any)
  await w.vm.retrySamples()
  expect(orderHandoverApi.retrySamples).toHaveBeenCalledWith(1)
  w.unmount()
})

it('工程任务派发失败时显示可重试并调用派发重试接口', async () => {
  const w = await render(
    preview({ order: { ...preview().order, workItemDispatchError: '该产品已有待处理的规范准备任务' } })
  )
  vi.mocked(orderHandoverApi.retryWorkItems).mockResolvedValue({ data: preview() } as any)
  await w.vm.retryWorkItems()
  expect(orderHandoverApi.retryWorkItems).toHaveBeenCalledWith(1)
  w.unmount()
})

it('展示审核后处理异步事件状态并重试失败项', async () => {
  const w = await render(
    preview({
      asyncEvents: [
        {
          id: 9,
          eventCode: 'order.sample.create',
          eventName: '生成样品单',
          status: 3,
          statusLabel: '失败',
          retryCount: 5,
          maxRetry: 5,
          lastError: '来源订单打样资料不可用',
          failed: true,
          createTime: '2026-12-15 10:00:00',
          finishedTime: '2026-12-15 10:05:00',
        },
      ],
    })
  )
  expect(w.vm.asyncEvents).toHaveLength(1)
  expect(w.vm.hasAsyncFailed).toBe(true)
  vi.mocked(orderHandoverApi.retryAsyncEvents).mockResolvedValue({ data: preview() } as any)
  await w.vm.retryAsyncEvents()
  expect(orderHandoverApi.retryAsyncEvents).toHaveBeenCalledWith(1)
  w.unmount()
})
