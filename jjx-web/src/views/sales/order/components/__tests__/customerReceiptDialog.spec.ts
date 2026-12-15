import { beforeEach, expect, it, vi } from 'vitest'
import { flushPromises, shallowMount } from '@vue/test-utils'
import CustomerReceiptDialog from '../CustomerReceiptDialog.vue'
import { customerReceiptApi } from '@/api/sales/customerReceipt'

vi.mock('@/api/sales/customerReceipt', () => ({ customerReceiptApi: { images: vi.fn(), confirm: vi.fn() } }))

beforeEach(() => vi.clearAllMocks())

it('打开时加载确认时规范版本，提交回签调用接口并通知成功', async () => {
  vi.mocked(customerReceiptApi.images).mockResolvedValue({
    data: [{ itemId: 11, productId: 12, productCode: 'YL-001-MEOO', productName: '产品', versionId: 3, versionNo: 'V1.0', files: [] }],
  } as any)
  vi.mocked(customerReceiptApi.confirm).mockResolvedValue({ data: 2 } as any)
  const w = shallowMount(CustomerReceiptDialog, {
    props: { modelValue: true, orderId: 50 },
    global: {
      stubs: {
        ElDialog: { template: '<div><slot /><slot name="footer" /></div>' },
        ElForm: true,
        ElFormItem: true,
        ElInput: true,
        ElDatePicker: true,
        ElButton: true,
        AttachmentUploader: true,
      },
    },
  })
  await flushPromises()
  expect(customerReceiptApi.images).toHaveBeenCalledWith(50)
  expect(w.vm.confirmationImages[0].versionNo).toBe('V1.0')
  w.vm.form.confirmedBy = '客户A'
  w.vm.form.confirmMethod = '邮件'
  w.vm.form.confirmedAt = '2026-12-15T10:00:00'
  w.vm.form.attachmentId = 7
  await w.vm.submit()
  expect(customerReceiptApi.confirm).toHaveBeenCalledWith(50, {
    confirmMethod: '邮件',
    confirmedBy: '客户A',
    confirmedAt: '2026-12-15T10:00:00',
    remark: '',
    attachmentId: 7,
  })
  expect(w.emitted('success')).toHaveLength(1)
  w.unmount()
})
