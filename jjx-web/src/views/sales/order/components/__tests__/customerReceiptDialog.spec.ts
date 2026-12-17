import { beforeEach, expect, it, vi } from 'vitest'
import { flushPromises, shallowMount } from '@vue/test-utils'
import CustomerReceiptDialog from '../CustomerReceiptDialog.vue'
import { customerReceiptApi } from '@/api/sales/customerReceipt'
import { confirmationDocumentApi } from '@/api/sales/confirmationDocument'

vi.mock('@/api/sales/customerReceipt', () => ({ customerReceiptApi: { images: vi.fn(), confirm: vi.fn() } }))
vi.mock('@/api/sales/confirmationDocument', () => ({
  confirmationDocumentApi: { versions: vi.fn(), send: vi.fn(), detail: vi.fn(), generate: vi.fn() },
}))

const stubs = {
  ElDialog: { template: '<div><slot /><slot name="footer" /></div>' },
  ElForm: true,
  ElFormItem: true,
  ElInput: true,
  ElDatePicker: true,
  ElButton: true,
  ElAlert: true,
  AttachmentUploader: true,
}

beforeEach(() => {
  vi.clearAllMocks()
  vi.mocked(customerReceiptApi.images).mockResolvedValue({
    data: [{ itemId: 11, productId: 12, productCode: 'YL-001-MEOO', productName: '产品', versionId: 3, versionNo: 'V1.0', files: [] }],
  } as any)
  vi.mocked(confirmationDocumentApi.versions).mockResolvedValue({
    data: [{
      id: 3, orderId: 50, versionNo: 2, sha256: 'x'.repeat(64),
      createBy: 'sales', createTime: '2026-12-15T09:00:00',
      sentTime: '2026-12-15T09:30:00', sentBy: 'sales',
    }],
  } as any)
})

it('打开时加载确认时规范版本，提交回签调用接口并带上最新已发送版本', async () => {
  vi.mocked(customerReceiptApi.confirm).mockResolvedValue({ data: 2 } as any)
  const w = shallowMount(CustomerReceiptDialog, {
    props: { modelValue: true, orderId: 50 },
    global: { stubs },
  })
  await flushPromises()
  expect(customerReceiptApi.images).toHaveBeenCalledWith(50)
  expect(confirmationDocumentApi.versions).toHaveBeenCalledWith(50)
  expect(w.vm.confirmationImages[0].versionNo).toBe('V1.0')
  expect(w.vm.latestSentDocument?.versionNo).toBe(2)
  w.vm.form.confirmedBy = '客户A'
  w.vm.form.confirmMethod = '邮件确认'
  w.vm.form.confirmedAt = '2026-12-15T10:00:00'
  w.vm.form.attachmentId = 7
  await w.vm.submit()
  expect(customerReceiptApi.confirm).toHaveBeenCalledWith(50, {
    documentId: 3,
    confirmMethod: '邮件确认',
    confirmedBy: '客户A',
    confirmedAt: '2026-12-15T10:00:00',
    remark: '',
    attachmentId: 7,
  })
  expect(w.emitted('success')).toHaveLength(1)
  w.unmount()
})

it('确认书未发送时不能提交回签', async () => {
  vi.mocked(confirmationDocumentApi.versions).mockResolvedValue({
    data: [{ id: 3, orderId: 50, versionNo: 1, sha256: 'x'.repeat(64), createBy: 'sales', createTime: '2026-12-15T09:00:00' }],
  } as any)
  const w = shallowMount(CustomerReceiptDialog, {
    props: { modelValue: true, orderId: 50 },
    global: { stubs },
  })
  await flushPromises()
  expect(w.vm.latestSentDocument).toBeNull()
  w.vm.form.confirmedBy = '客户A'
  w.vm.form.confirmMethod = '邮件确认'
  w.vm.form.confirmedAt = '2026-12-15T10:00:00'
  w.vm.form.attachmentId = 7
  await w.vm.submit()
  expect(customerReceiptApi.confirm).not.toHaveBeenCalled()
  w.unmount()
})
