import { beforeEach, expect, it, vi } from 'vitest'
import { flushPromises, shallowMount } from '@vue/test-utils'
import { ElMessageBox } from 'element-plus'
import SendConfirmationDialog from '../SendConfirmationDialog.vue'
import { orderConfirmationApi } from '@/api/sales/orderConfirmation'
import { customerReceiptApi } from '@/api/sales/customerReceipt'
import { confirmationDocumentApi } from '@/api/sales/confirmationDocument'
import { ConfirmationDocumentStatusEnum } from '@/enums/sales/OrderConfirmationEnum'

vi.mock('@/api/sales/orderConfirmation', () => ({
  orderConfirmationApi: {
    summary: vi.fn(),
    submitCheck: vi.fn(),
    history: vi.fn(),
    decide: vi.fn(),
    approveWaiver: vi.fn(),
  },
}))
vi.mock('@/api/sales/customerReceipt', () => ({
  customerReceiptApi: { images: vi.fn(), list: vi.fn(), confirm: vi.fn() },
}))
vi.mock('@/api/sales/confirmationDocument', () => ({
  confirmationDocumentApi: {
    versions: vi.fn(),
    status: vi.fn(),
    send: vi.fn(),
    detail: vi.fn(),
    generate: vi.fn(),
  },
}))
vi.mock('@/api/system/attachment', () => ({
  attachmentApi: { downloadUrl: vi.fn((id: number) => `/attachment/${id}`) },
}))
const permissions = vi.hoisted(() => ({ value: true }))
vi.mock('@/store/modules/user', () => ({
  useUserStore: () => ({ hasPermission: () => permissions.value }),
}))

const basis = (itemId: number) => ({
  orderId: 7,
  itemId,
  customerId: 1,
  productId: 100,
  specVersionId: 3,
  fingerprint: 'fp',
  customerVersion: 'A',
  changeDescription: '',
})
const line = (itemId: number, over: Record<string, unknown> = {}) => ({
  itemId,
  productCode: 'P001',
  productName: '产品A',
  assessment: { basis: basis(itemId), suggestion: 'REUSABLE', historyIds: [5], reasons: [] },
  record: null,
  flow: 'UNDECIDED',
  ...over,
})
const summary = (lines: unknown[], flow = 'UNDECIDED') => ({ data: { orderId: 7, flow, lines } })
const sentDocument = () => ({
  id: 21,
  orderId: 7,
  versionNo: 1,
  sha256: 's'.repeat(64),
  createBy: 'tester',
  createTime: '2026-12-16T10:00:00',
  sentTime: '2026-12-16T10:00:01',
  sentBy: 'tester',
  snapshot: {
    schema: 1,
    company: { name: '公司', address: '地址', phone: '电话', email: '', logo: '' },
    order: { orderNo: 'SO7', customerName: '客户' },
    items: [
      {
        itemId: 11,
        productCode: 'P001',
        productName: '产品A',
        confirmationImages: [
          {
            attachmentId: 501,
            fileName: 'confirm.pdf',
            documentType: 'ENG_CFM',
            sha256: 'a'.repeat(64),
            version: '1',
          },
        ],
      },
    ],
  },
})
const sentVersion = (over: Record<string, unknown> = {}) => ({
  id: 21,
  orderId: 7,
  versionNo: 1,
  sha256: 's'.repeat(64),
  createBy: 'tester',
  createTime: '2026-12-16T10:00:00',
  sentTime: '2026-12-16T10:00:01',
  sentBy: 'tester',
  ...over,
})
const sendStatus = (over: Record<string, unknown> = {}) => ({
  data: {
    orderId: 7,
    orderStatus: 4,
    signed: false,
    ready: true,
    sendable: true,
    contentChanged: false,
    state: ConfirmationDocumentStatusEnum.UNSENT.value,
    latestSent: null,
    sendRecords: [],
    ...over,
  },
})
const readyLine = () =>
  line(11, {
    record: {
      id: 31,
      conclusion: 'REUSE_HISTORY',
      stage: 'IMAGE_READY',
      historyId: 5,
      reason: '',
      basis: basis(11),
      operator: 'reviewer',
      approver: null,
      approvalReason: null,
      operatedAt: '2026-12-16T10:00:00',
    },
    flow: 'READY',
  })
const stubs = {
  ElDialog: { template: '<div><slot /><slot name="footer" /></div>' },
  ElAlert: true,
  ElTable: true,
  ElTableColumn: true,
  ElTag: true,
  ElButton: true,
  ElSelect: true,
  ElOption: true,
  ElForm: true,
  ElFormItem: true,
  ElInput: true,
  A4Canvas: true,
  ElEmpty: true,
}

async function render() {
  const w = shallowMount(SendConfirmationDialog, {
    props: { modelValue: true, orderId: 7, orderNo: 'SO7' },
    global: { stubs },
  })
  await flushPromises()
  return w
}

beforeEach(() => {
  vi.clearAllMocks()
  permissions.value = true
  vi.mocked(customerReceiptApi.images).mockResolvedValue({
    data: [{
      itemId: 11, productId: 100, productCode: 'P001', productName: '产品A', versionId: 3, versionNo: 'V1.0', versionStatus: 'PUBLISHED',
      files: [{ attachmentId: 501, fileName: 'confirm.pdf', documentType: 'ENG_CFM', sha256: 'a'.repeat(64) }],
    }],
  } as any)
  vi.mocked(confirmationDocumentApi.versions).mockResolvedValue({ data: [] } as any)
  vi.mocked(confirmationDocumentApi.status).mockResolvedValue(sendStatus() as any)
  vi.mocked(confirmationDocumentApi.detail).mockResolvedValue({ data: sentDocument() } as any)
})

it('历史选项只展示可沿用记录，并显示规范版本号和状态而不是无版本', async () => {
  const historyRecord = (id: number, specVersionId = 3) => ({
    id,
    conclusion: 'REUSE_HISTORY',
    stage: 'CUSTOMER_CONFIRMED',
    historyId: null,
    reason: '',
    basis: { ...basis(11), specVersionId, orderId: 8 },
    operator: 'reviewer',
    approver: null,
    approvalReason: null,
    operatedAt: '2026-12-21T15:53:00',
  })
  vi.mocked(orderConfirmationApi.summary).mockResolvedValueOnce(summary([line(11)]) as any)
  vi.mocked(orderConfirmationApi.history).mockResolvedValue({
    data: {
      records: [
        { record: historyRecord(5), imageValid: true },
        { record: historyRecord(6), imageValid: true },
      ],
      hasMore: false,
      pageNum: 1,
      pageSize: 20,
    },
  } as any)
  const w = await render()
  w.vm.openDecision(w.vm.summary!.lines[0])
  await w.vm.loadHistory()
  expect(w.vm.historyOptions.map((entry) => entry.record.id)).toEqual([5])
  expect(w.vm.historyLabel(w.vm.historyOptions[0])).toContain('V1.0（已发布）')
  w.unmount()
})

it('没有可沿用历史时不允许沿用并要求改选新出图', async () => {
  vi.mocked(orderConfirmationApi.summary).mockResolvedValueOnce(
    summary([
      line(11, {
        assessment: {
          basis: basis(11),
          suggestion: 'ENGINEERING_CHANGED',
          historyIds: [],
          reasons: ['没有相同工程指纹的有效确认基准'],
        },
      }),
    ]) as any,
  )
  const w = await render()
  w.vm.openDecision(w.vm.summary!.lines[0])
  expect(w.vm.decisionCanReuseHistory).toBe(false)
  w.vm.decisionForm.conclusion = 'REUSE_HISTORY'
  w.vm.decisionForm.historyId = 5
  await w.vm.submitDecision()
  await flushPromises()
  expect(orderConfirmationApi.decide).not.toHaveBeenCalled()
  w.unmount()
})

it('缺结论时在发送弹窗补录保存，齐套后才可发送并一次完成发送', async () => {
  vi.mocked(orderConfirmationApi.summary)
    .mockResolvedValueOnce(summary([line(11)]) as any)
    .mockResolvedValueOnce(summary([readyLine()], 'READY') as any)
  vi.mocked(orderConfirmationApi.decide).mockResolvedValue({ data: {} } as any)
  vi.mocked(confirmationDocumentApi.send).mockResolvedValue({ data: sentDocument() } as any)
  const w = await render()
  expect(w.vm.canSend).toBe(false)
  expect(w.vm.summary?.lines[0].flow).toBe('UNDECIDED')
  w.vm.openDecision(w.vm.summary!.lines[0])
  w.vm.decisionForm.conclusion = 'REUSE_HISTORY'
  w.vm.decisionForm.historyId = 5
  await w.vm.submitDecision()
  await flushPromises()
  expect(orderConfirmationApi.decide).toHaveBeenCalledWith(7, 11, {
    conclusion: 'REUSE_HISTORY',
    customerVersion: 'A',
    changeDescription: '',
    historyId: 5,
    reason: '',
    expectedRecordId: 0,
  })
  expect(w.vm.canSend).toBe(true)
  await w.vm.send()
  await flushPromises()
  expect(confirmationDocumentApi.send).toHaveBeenCalledExactlyOnceWith(7)
  expect(confirmationDocumentApi.generate).not.toHaveBeenCalled()
  expect(w.vm.sentDocument?.versionNo).toBe(1)
  expect(w.emitted('success')).toHaveLength(1)
  w.unmount()
})

it('未齐套或内容未保存时不发送，发送中重复点击只请求一次', async () => {
  vi.mocked(orderConfirmationApi.summary).mockResolvedValueOnce(summary([line(11)]) as any)
  const w = await render()
  await w.vm.send()
  expect(confirmationDocumentApi.send).not.toHaveBeenCalled()
  w.unmount()

  vi.mocked(orderConfirmationApi.summary).mockResolvedValueOnce(
    summary([readyLine()], 'READY') as any
  )
  let resolveSend: (value: any) => void = () => {}
  const pending = new Promise((resolve) => { resolveSend = resolve })
  vi.mocked(confirmationDocumentApi.send).mockReturnValueOnce(pending as any)
  const w2 = await render()
  const first = w2.vm.send()
  const second = w2.vm.send()
  await Promise.resolve()
  expect(confirmationDocumentApi.send).toHaveBeenCalledTimes(1)
  resolveSend({ data: sentDocument() })
  await first
  await second
  await flushPromises()
  expect(w2.vm.sentDocument?.versionNo).toBe(1)
  w2.unmount()
})

it('发送成功后直接查看打印下载原确认文件，不再套确认书版式', async () => {
  vi.mocked(orderConfirmationApi.summary).mockResolvedValueOnce(
    summary([readyLine()], 'READY') as any
  )
  vi.mocked(confirmationDocumentApi.send).mockResolvedValue({ data: sentDocument() } as any)
  const open = vi.spyOn(window, 'open').mockReturnValue(null)
  const click = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {})
  const w = await render()
  await w.vm.send()
  await flushPromises()
  expect(w.vm.sourceFiles).toHaveLength(1)
  expect(w.vm.sourceFiles[0].fileName).toBe('confirm.pdf')
  await w.vm.printSourceFiles()
  expect(open).toHaveBeenCalledWith('/attachment/501', '_blank')
  w.vm.downloadSourceFiles()
  expect(click).toHaveBeenCalled()
  expect(w.vm.sourceFiles[0].attachmentId).toBe(501)
  open.mockRestore()
  click.mockRestore()
  w.unmount()
})

it('无发送权限时不可发送', async () => {
  permissions.value = false
  vi.mocked(orderConfirmationApi.summary).mockResolvedValueOnce(
    summary([readyLine()], 'READY') as any
  )
  const w = await render()
  expect(w.vm.canSend).toBe(false)
  w.unmount()
})

it('已发送且内容未变：显示已发送 Vn 与最近重发记录，重发需二次确认并提示服务端结果', async () => {
  const version = sentVersion()
  vi.mocked(orderConfirmationApi.summary).mockResolvedValueOnce(
    summary([readyLine()], 'READY') as any
  )
  vi.mocked(confirmationDocumentApi.versions).mockResolvedValue({ data: [version] } as any)
  vi.mocked(confirmationDocumentApi.status).mockResolvedValue(sendStatus({
    state: ConfirmationDocumentStatusEnum.SENT.value,
    latestSent: { id: 21, versionNo: 1, sentTime: version.sentTime, sentBy: version.sentBy },
    sendRecords: [{
      id: 1, action: '发送确认书', versionNo: 1, documentId: 21, resend: false,
      versionCreated: true, operator: 'tester', operatorName: '测试员',
      sentTime: version.sentTime, changes: ['发送确认书 V1'],
    }],
  }) as any)
  const confirm = vi.spyOn(ElMessageBox, 'confirm').mockResolvedValue('confirm' as any)
  vi.mocked(confirmationDocumentApi.send).mockResolvedValue({
    data: { ...sentDocument(), sendAction: '重新发送确认书', resend: true, versionCreated: false },
  } as any)
  const w = await render()
  expect(w.vm.documentState).toBe(ConfirmationDocumentStatusEnum.SENT.value)
  expect(w.vm.sendButtonLabel).toBe('重新发送')
  expect(w.vm.showSendAction).toBe(true)
  expect(w.vm.canSend).toBe(true)
  expect(w.vm.stateAlert?.title).toContain('已发送')
  expect(w.vm.stateAlert?.title).not.toContain('可以发送')
  expect(w.vm.latestSendRecord?.operatorName).toBe('测试员')
  await w.vm.send()
  await flushPromises()
  expect(confirm).toHaveBeenCalledOnce()
  expect(String(confirm.mock.calls[0][0])).toContain('不生成新版本')
  expect(confirmationDocumentApi.send).toHaveBeenCalledExactlyOnceWith(7)
  expect(w.vm.justSent).toBe(true)
  expect(w.vm.sentAlertTitle).toContain('已重新发送')
  expect(w.emitted('success')).toHaveLength(1)
  confirm.mockRestore()
  w.unmount()
})

it('已发送且内容变化：提示将生成新版本且旧版作废，确认后发送新版本', async () => {
  const version = sentVersion()
  vi.mocked(orderConfirmationApi.summary).mockResolvedValueOnce(
    summary([readyLine()], 'READY') as any
  )
  vi.mocked(confirmationDocumentApi.versions).mockResolvedValue({ data: [version] } as any)
  vi.mocked(confirmationDocumentApi.status).mockResolvedValue(sendStatus({
    state: ConfirmationDocumentStatusEnum.CHANGED.value,
    contentChanged: true,
    latestSent: { id: 21, versionNo: 1, sentTime: version.sentTime, sentBy: version.sentBy },
  }) as any)
  const confirm = vi.spyOn(ElMessageBox, 'confirm').mockResolvedValue('confirm' as any)
  vi.mocked(confirmationDocumentApi.send).mockResolvedValue({
    data: {
      ...sentDocument(),
      id: 22,
      versionNo: 2,
      sendAction: '发送确认书新版本',
      resend: true,
      versionCreated: true,
    },
  } as any)
  const w = await render()
  expect(w.vm.documentState).toBe(ConfirmationDocumentStatusEnum.CHANGED.value)
  expect(w.vm.sendButtonLabel).toBe('发送新版本')
  expect(w.vm.stateAlert?.title).toContain('新版本')
  expect(w.vm.stateAlert?.title).toContain('旧版本')
  await w.vm.send()
  await flushPromises()
  expect(confirm).toHaveBeenCalledOnce()
  expect(String(confirm.mock.calls[0][0])).toContain('作废')
  expect(w.vm.sentDocument?.versionNo).toBe(2)
  expect(w.vm.sentAlertTitle).toContain('旧版本已作废')
  expect(w.emitted('success')).toHaveLength(1)
  confirm.mockRestore()
  w.unmount()
})

it.each([
  [ConfirmationDocumentStatusEnum.SIGNED.value, 6, true, '已回签'],
  [ConfirmationDocumentStatusEnum.CONFIRMED.value, 6, false, '已确认'],
])('已回签/已确认（%s）：只读且不出现发送按钮', async (state, orderStatus, signed, text) => {
  const version = sentVersion()
  vi.mocked(orderConfirmationApi.summary).mockResolvedValueOnce(
    summary([readyLine()], 'READY') as any
  )
  vi.mocked(confirmationDocumentApi.versions).mockResolvedValue({ data: [version] } as any)
  vi.mocked(confirmationDocumentApi.status).mockResolvedValue(sendStatus({
    state,
    orderStatus,
    signed,
    sendable: false,
    latestSent: { id: 21, versionNo: 1, sentTime: version.sentTime, sentBy: version.sentBy },
  }) as any)
  const w = await render()
  expect(w.vm.showSendAction).toBe(false)
  expect(w.vm.canSend).toBe(false)
  expect(w.vm.stateAlert?.title).toContain(text)
  w.unmount()
})