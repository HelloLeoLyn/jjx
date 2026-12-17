import { createRequire } from 'node:module'
const req = createRequire(process.cwd() + '/package.json')
const Schema = req(req.resolve('async-validator', { paths: [req.resolve('element-plus')] })).default
vi.mock('element-plus/es/components/base/style/css', () => ({}))
vi.mock('element-plus/es/components/dialog/style/css', () => ({}))
vi.mock('element-plus/es/components/form/style/css', () => ({}))
vi.mock('element-plus/es/components/form-item/style/css', () => ({}))
vi.mock('element-plus/es/components/input/style/css', () => ({}))
vi.mock('element-plus/es/components/radio/style/css', () => ({}))
vi.mock('element-plus/es/components/radio-group/style/css', () => ({}))
vi.mock('element-plus/es/components/divider/style/css', () => ({}))
vi.mock('element-plus/es/components/button/style/css', () => ({}))
vi.mock('element-plus/es/components/message/style/css', () => ({}))
import { beforeEach, expect, it, vi } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { defineComponent, h, ref } from 'vue'
import { readFileSync } from 'node:fs'
import ts from 'typescript'
import { ElRadioGroup, ElInput } from 'element-plus'
import ReviewDialog from '../ReviewDialog.vue'
import AttachmentCenter from '@/components/attachment/AttachmentCenter.vue'
import { orderStatusApi } from '@/api/sales/orderStatus'
import { orderHandoverApi } from '@/api/sales/handover'
import { SalesOrderStatusEnum } from '@/enums/sales/OrderEnum'
import { ConfirmationDocumentStatusEnum } from '@/enums/sales/OrderConfirmationEnum'
vi.mock('@/api/sales/orderStatus', () => ({
  orderStatusApi: {
    approveOrder: vi.fn(),
    rejectOrder: vi.fn(),
    startReview: vi.fn(),
  },
}))
vi.mock('@/api/sales/order', () => ({
  orderApi: {
    getOrder: vi.fn(async () => ({
      data: {
        orderId: 7,
        orderNo: 'SO7',
        customerName: '客户',
        totalAmount: 1234,
      },
    })),
  },
}))
vi.mock('@/api/sales/handover', () => ({
  orderHandoverApi: {
    preview: vi.fn(async () => ({
      data: {
        order: {
          orderId: 7,
          orderNo: 'SO7',
          customerId: 1,
          customerName: '客户',
          deliveryDate: '2026-12-20',
          orderStatus: 3,
          handoverNote: null,
          sampleCreateError: null,
          workItemDispatchError: null,
        },
        items: [
          {
            itemId: 11,
            productId: 100,
            productCode: 'P001',
            productName: '产品A',
            quantity: 10,
            unitPrice: 1,
            customerVersion: '',
            specVersionId: null,
            specVersionNo: null,
            specStatus: 'NEED_PREP',
            specStatusLabel: '需制定',
            needSample: 1,
            sampleSuggestion: 1,
            groupKey: 'ENGINEERING',
            assigneeId: null,
            assigneeName: null,
            expectDate: '2026-12-20',
          },
        ],
        errors: [],
        summary: { specCount: 1, sampleCount: 1, failedCount: 0 },
      },
    })),
    save: vi.fn(),
    retrySamples: vi.fn(),
    retryWorkItems: vi.fn(),
  },
}))
vi.mock('@/store/modules/user', () => ({
  useUserStore: () => ({ userInfo: { userName: '审核员' } }),
}))
vi.mock('@/components/attachment/AttachmentCenter.vue', () => ({
  default: {
    props: ['sourceId'],
    emits: ['bound', 'unbound'],
    data: () => ({ uploading: false, pendingCount: 0 }),
    template: '<div class="attachments" />',
  },
}))
const slot = defineComponent({
  setup(_, { slots }) {
    return () => h('div', [slots.default?.(), slots.footer?.()])
  },
})
const button = defineComponent({
  props: ['disabled', 'loading'],
  setup(p, { slots }) {
    return () => h('button', { disabled: p.disabled || p.loading }, slots.default?.())
  },
})
// 表单容器隔离 Element Plus 外部模块的 CJS 加载；用真实 async-validator 执行业务规则。
const form = defineComponent({
  props: ['model', 'rules'],
  setup(p, { slots, expose }) {
    const error = ref('')
    expose({
      async validate() {
        try {
          await new Schema(p.rules).validate(p.model, { suppressWarning: true })
          return true
        } catch (e: any) {
          error.value = e.errors[0].message
          throw e
        }
      },
      clearValidate() {
        error.value = ''
      },
      resetFields() {
        error.value = ''
      },
    })
    return () => h('form', [slots.default?.(), h('p', error.value)])
  },
})
const formItem = defineComponent({
  props: ['label'],
  setup(p, { slots }) {
    return () => h('label', [p.label, slots.default?.()])
  },
})
async function render() {
  const w = mount(ReviewDialog, {
    props: { modelValue: false, orderId: 7 },
    global: {
      stubs: {
        ElDialog: slot,
        ElButton: button,
        ElDivider: slot,
        ElForm: form,
        ElFormItem: formItem,
      },
    },
  })
  await w.setProps({ modelValue: true })
  await flushPromises()
  return w
}
const submit = (w: Awaited<ReturnType<typeof render>>) =>
  w.findAll('button').find((b) => b.text() === '提交审核结果')!
const choose = async (w: Awaited<ReturnType<typeof render>>, result: string) => {
  w.getComponent(ElRadioGroup).vm.$emit('update:modelValue', result)
  await flushPromises()
}
beforeEach(() => vi.clearAllMocks())
it('不预选，展示订单及审核人，关闭重开仍需选择', async () => {
  const w = await render()
  expect(w.getComponent(ElRadioGroup).props('modelValue')).toBeUndefined()
  expect(submit(w).attributes('disabled')).toBeDefined()
  expect(w.findAllComponents(ElInput).map((x) => x.props('modelValue'))).toEqual(
    expect.arrayContaining(['SO7', '客户', '1,234.00', '审核员'])
  )
  // 审核只读交接要求，不再出现确认预判/正式结论。
  expect(w.text()).toContain('工程交接要求')
  expect(w.text()).toContain('需制定')
  expect(w.text()).toContain('需打样')
  expect(w.text()).toContain('交接确认尚未保存')
  expect(w.text()).not.toContain('待人工判断')
  expect(w.text()).not.toContain('正式结论')
  await choose(w, 'approve')
  await w
    .findAll('button')
    .find((b) => b.text() === '取消')!
    .trigger('click')
  await w.setProps({ modelValue: false })
  await w.setProps({ modelValue: true })
  expect(w.getComponent(ElRadioGroup).props('modelValue')).toBeUndefined()
  w.unmount()
})
it('交接已保存时不显示未保存黄条', async () => {
  const response = await orderHandoverApi.preview(7)
  ;(response.data as any).order.handoverNote = '已交接：需制定规范1条'
  vi.mocked(orderHandoverApi.preview).mockResolvedValueOnce(response)
  const w = await render()
  expect(w.text()).toContain('工程交接要求')
  expect(w.text()).not.toContain('交接确认尚未保存')
  w.unmount()
})
it('驳回必填原因，切换通过后可选填；附件引用及成功回调保留', async () => {
  const w = await render()
  await choose(w, 'reject')
  expect(w.text()).toContain('驳回原因')
  await submit(w).trigger('click')
  await flushPromises()
  expect(orderStatusApi.rejectOrder).not.toHaveBeenCalled()
  expect(w.text()).toContain('请填写驳回原因')
  await choose(w, 'approve')
  expect(w.text()).toContain('审核意见')
  expect(w.text()).not.toContain('请填写驳回原因')
  const center = w.getComponent(AttachmentCenter)
  expect(center.props('sourceId')).toBe(7)
  center.vm.$emit('bound', { refId: 11 })
  center.vm.$emit('bound', { refId: 12 })
  center.vm.$emit('unbound', { refId: 11 })
  await submit(w).trigger('click')
  await flushPromises()
  expect(orderStatusApi.approveOrder).toHaveBeenCalledWith(7, '', [12])
  expect(w.emitted('success')).toHaveLength(1)
  w.unmount()
})
it('驳回提交原因，提交中禁用并防止重复调用', async () => {
  let resolve!: () => void
  vi.mocked(orderStatusApi.rejectOrder).mockImplementationOnce(
    () =>
      new Promise<void>((r) => {
        resolve = r
      }) as any
  )
  const w = await render()
  await choose(w, 'reject')
  await w.get('textarea').setValue('交期需调整')
  await submit(w).trigger('click')
  await flushPromises()
  await submit(w).trigger('click')
  expect(orderStatusApi.rejectOrder).toHaveBeenCalledExactlyOnceWith(7, '交期需调整', [])
  expect(submit(w).attributes('disabled')).toBeDefined()
  resolve()
  await flushPromises()
  w.unmount()
})
it.each(['uploading', 'pendingCount'])('附件 %s 未完成时不提交，完成后可重试', async (field) => {
  const w = await render()
  await choose(w, 'approve')
  const center = w.getComponent(AttachmentCenter)
  await center.setData({ [field]: field === 'uploading' ? true : 1 })
  await submit(w).trigger('click')
  await flushPromises()
  expect(orderStatusApi.approveOrder).not.toHaveBeenCalled()
  expect(submit(w).attributes('disabled')).toBeUndefined()
  await center.setData({ uploading: false, pendingCount: 0 })
  await submit(w).trigger('click')
  await flushPromises()
  expect(orderStatusApi.approveOrder).toHaveBeenCalledOnce()
  w.unmount()
})
// 执行列表真实动作定义及处理函数，隔离无关弹窗。
const source = readFileSync('src/views/sales/order/index.vue', 'utf8')
function listHarness() {
  const actions =
    source.slice(source.indexOf('const statusIs'), source.indexOf('const orderRowActions')) +
    source.slice(
      source.indexOf('const orderRowActions'),
      source.indexOf('\nconst handleOrderRowAction')
    ) +
    '\n'
  const handlers = source.slice(
    source.indexOf('const startingReviewIds'),
    source.indexOf('// 重新提交审核')
  )
  const body = ts.transpile(
    actions + handlers + '\nreturn {orderRowActions, confirmationSendStates, confirmationStateLabel, confirmationLatestSentText, confirmationSendLabel, handleStartReview, handleReview}',
    { target: ts.ScriptTarget.ES2022 }
  )
  const visible = ref(false),
    orderId = ref(0),
    getList = vi.fn()
  const api = { startReview: vi.fn(async () => {}) },
    confirm = vi.fn(async () => {})
  const result = new Function(
    'ref',
    'SalesOrderStatusEnum',
    'ConfirmationDocumentStatusEnum',
    'reviewDialogVisible',
    'currentOrderId',
    'getList',
    'orderStatusApi',
    'ElMessageBox',
    'ElMessage',
    body
  )(
    ref,
    SalesOrderStatusEnum,
    ConfirmationDocumentStatusEnum,
    visible,
    orderId,
    getList,
    api,
    { confirm },
    { warning: vi.fn(), error: vi.fn(), success: vi.fn() }
  )
  return { ...result, visible, orderId, getList, api, confirm }
}
it('已审核订单提供客户回签入口，其他状态不显示', () => {
  const h = listHarness()
  const receipt = h.orderRowActions.find((a: any) => a.key === 'receipt')
  expect(receipt?.permission).toBe('sales:order:confirmation:receipt:edit')
  for (const status of SalesOrderStatusEnum.items) {
    const row = { orderStatus: status.value }
    expect(receipt.visible({ row })).toBe(status.value === SalesOrderStatusEnum.REVIEWED.value)
  }
})

it('已审核订单列表提供发送确认书入口，放在客户回签前，其他状态不显示', () => {
  const h = listHarness()
  const send = h.orderRowActions.find((a: any) => a.key === 'send')
  const receipt = h.orderRowActions.find((a: any) => a.key === 'receipt')
  const reviewed = { orderId: 9, orderStatus: SalesOrderStatusEnum.REVIEWED.value }
  expect(send?.label({ row: reviewed })).toBe('发送确认书')
  expect(send?.permission).toBe('sales:order:edit')
  expect(h.orderRowActions.indexOf(send)).toBeLessThan(h.orderRowActions.indexOf(receipt))
  for (const status of SalesOrderStatusEnum.items) {
    const row = { orderStatus: status.value }
    expect(send.visible({ row })).toBe(status.value === SalesOrderStatusEnum.REVIEWED.value)
  }
})

it('客户回签仅在最新确认书已发送且未回签时可用', () => {
  const h = listHarness()
  const receipt = h.orderRowActions.find((a: any) => a.key === 'receipt')
  const row = { orderId: 9, orderStatus: SalesOrderStatusEnum.REVIEWED.value }
  expect(receipt.disabled({ row })).toBe(true)
  h.confirmationSendStates.value[9] = { state: ConfirmationDocumentStatusEnum.UNSENT.value }
  expect(receipt.disabled({ row })).toBe(true)
  h.confirmationSendStates.value[9] = { state: ConfirmationDocumentStatusEnum.SENT.value }
  expect(receipt.disabled({ row })).toBe(false)
  h.confirmationSendStates.value[9] = { state: ConfirmationDocumentStatusEnum.CHANGED.value }
  expect(receipt.visible({ row })).toBe(true)
  expect(receipt.disabled({ row })).toBe(true)
  expect(String(receipt.disabledReason({ row }))).toContain('发送新版本')
  h.confirmationSendStates.value[9] = { state: ConfirmationDocumentStatusEnum.SIGNED.value }
  expect(receipt.visible({ row })).toBe(false)
  const send = h.orderRowActions.find((a: any) => a.key === 'send')
  expect(send.visible({ row })).toBe(false)
})

it('列表识别已发送 Vn（时间/发送人）、内容变化与已回签，并切换发送按钮文案', () => {
  const h = listHarness()
  const row = { orderId: 9, orderStatus: SalesOrderStatusEnum.REVIEWED.value }
  h.confirmationSendStates.value[9] = {
    state: ConfirmationDocumentStatusEnum.SENT.value,
    latestSent: { id: 21, versionNo: 2, sentTime: '2026-12-17T10:00:00', sentBy: 'sales' },
    sendRecords: [{
      id: 7, action: '重新发送确认书', versionNo: 2, documentId: 21, resend: true,
      versionCreated: false, operator: 'sales', operatorName: '销售员',
      sentTime: '2026-12-17T10:10:00', changes: [],
    }],
  }
  expect(h.confirmationStateLabel(row)).toBe('已发送 V2')
  expect(h.confirmationLatestSentText(row)).toContain('2026-12-17 10:10')
  expect(h.confirmationLatestSentText(row)).toContain('销售员')
  expect(h.confirmationSendLabel(row)).toBe('重新发送')

  h.confirmationSendStates.value[9] = {
    state: ConfirmationDocumentStatusEnum.CHANGED.value,
    latestSent: { id: 21, versionNo: 2, sentTime: '2026-12-17T10:00:00', sentBy: 'sales' },
    sendRecords: [],
  }
  expect(h.confirmationStateLabel(row)).toBe('需发送新版本（已发送 V2）')
  expect(h.confirmationSendLabel(row)).toBe('发送新版本')

  h.confirmationSendStates.value[9] = {
    state: ConfirmationDocumentStatusEnum.SIGNED.value,
    signed: true,
    latestSent: { id: 21, versionNo: 2, sentTime: '2026-12-17T10:00:00', sentBy: 'sales' },
    sendRecords: [],
  }
  expect(h.confirmationStateLabel(row)).toBe('已回签')
})

it('订单列表不再显示确认书工作台入口', () => {
  const h = listHarness()
  expect(h.orderRowActions.some((a: any) => a.key === 'print' || a.label === '确认书工作台')).toBe(false)
})
it('待审核和审核中均显示审核入口，权限各自保留', () => {
  const h = listHarness()
  const review = h.orderRowActions.filter((a: any) => a.permission === 'sales:order:approve')
  expect(review.map((a: any) => a.label)).toEqual(['审核'])
  const start = h.orderRowActions.find((a: any) => a.key === 'startReview')
  expect(start.label).toBe('审核')
  expect(start.permission).toBe('sales:order:review')
  for (const status of SalesOrderStatusEnum.items) {
    const row = { orderStatus: status.value }
    expect(review[0].visible({ row })).toBe(status.value === SalesOrderStatusEnum.REVIEWING.value)
    expect(start.visible({ row })).toBe(status.value === SalesOrderStatusEnum.PENDING_REVIEW.value)
  }
  h.handleReview({ orderId: 7 })
  expect(h.visible.value).toBe(true)
  expect(h.orderId.value).toBe(7)
})
it('待审核点击后直接打开审核窗口，不弹确认框；重复点击只请求一次', async () => {
  const h = listHarness()
  await Promise.all([h.handleStartReview({ orderId: 7 }), h.handleStartReview({ orderId: 7 })])
  expect(h.api.startReview).toHaveBeenCalledExactlyOnceWith(7)
  expect(h.getList).toHaveBeenCalledOnce()
  expect(h.confirm).not.toHaveBeenCalled()
  expect(h.visible.value).toBe(true)
  expect(h.orderId.value).toBe(7)
})

it('开始审核失败不打开窗口，允许重试', async () => {
  const h = listHarness()
  const log = vi.spyOn(console, 'error').mockImplementation(() => {})
  h.api.startReview.mockRejectedValueOnce(new Error('权限不足'))
  await h.handleStartReview({ orderId: 7 })
  expect(h.visible.value).toBe(false)
  expect(h.getList).not.toHaveBeenCalled()
  await h.handleStartReview({ orderId: 7 })
  expect(h.visible.value).toBe(true)
  log.mockRestore()
})

it('取消窗口后用同一行继续审核，不重复开始', async () => {
  const h = listHarness()
  const row = { orderId: 7, orderStatus: SalesOrderStatusEnum.PENDING_REVIEW.value }
  await h.handleStartReview(row)
  h.visible.value = false
  await h.handleStartReview(row)
  expect(h.api.startReview).toHaveBeenCalledOnce()
  expect(h.visible.value).toBe(true)
})
