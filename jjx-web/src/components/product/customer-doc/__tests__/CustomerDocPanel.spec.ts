import { describe, expect, it, vi, beforeEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { defineComponent } from 'vue'
import CustomerDocPanel from '../CustomerDocPanel.vue'
import { attachmentApi } from '@/api/system/attachment'
import { productWorkSpecApi } from '@/api/product/workSpec'

vi.mock('@/api/system/attachment', () => ({ attachmentApi: { customerDocs: vi.fn(), downloadUrl: (id: number) => `/dl/${id}` } }))
vi.mock('@/api/system/attachmentRef', () => ({ attachmentRefApi: { unbind: vi.fn() } }))
vi.mock('@/api/product/workSpec', () => ({
  normalizeWorkSpec: (value: any) => ({ revision: value?.revision || '', ...value }),
  productWorkSpecApi: { get: vi.fn(), listVersions: vi.fn(), saveCustomerPrint: vi.fn() },
}))

const rows = () => [
  {
    id: 100,
    ref_id: 11,
    biz_type: 'product',
    sourceType: '产品资料',
    file_name: '客户确认稿.pdf',
    category: '客户图纸',
    create_by: '张三',
    create_time: '2026-12-09 10:00:00',
  },
  {
    id: 101,
    ref_id: 22,
    biz_type: 'quotation',
    sourceType: '报价单',
    sourceNo: 'QT-1',
    file_name: '报价附件.pdf',
    category: '客户图纸',
    create_by: '李四',
    create_time: '2026-12-08 10:00:00',
  },
]

const UploadStub = defineComponent({
  name: 'AttachmentCenter',
  props: ['sourceType', 'sourceId', 'sourceNo', 'variant', 'editPerm', 'viewPerm', 'title'],
  template: '<div class="upload-stub">上传区</div>',
})

function mountPanel(props: Record<string, unknown> = {}) {
  return mount(CustomerDocPanel, {
    props: { productId: 3, productCode: 'P3', ...props },
    global: {
      directives: { hasPermi: {}, loading: {} },
      stubs: { AttachmentCenter: UploadStub },
    },
  })
}

beforeEach(() => {
  vi.clearAllMocks()
  vi.mocked(attachmentApi.customerDocs).mockResolvedValue({ data: rows() } as any)
  vi.mocked(productWorkSpecApi.get).mockResolvedValue({
    data: { revision: 'r1', customerPrintAttachmentIds: [] },
  } as any)
  vi.mocked(productWorkSpecApi.listVersions).mockResolvedValue({
    data: [{ status: 'DRAFT', versionNo: 'V1.0' }],
  } as any)
  vi.mocked(productWorkSpecApi.saveCustomerPrint).mockImplementation(
    async (_id: number, _revision: string, ids: number[]) =>
      ({ data: { revision: 'r2', customerPrintAttachmentIds: ids } }) as any
  )
})

describe('客供资料面板', () => {
  it('可编辑时给上传入口，并把本页上传的产品资料与单据归集放在同一张表', async () => {
    const wrapper = mountPanel()
    await flushPromises()

    expect(wrapper.find('.upload-stub').exists()).toBe(true)
    const text = wrapper.text()
    expect(text).toContain('客户确认稿.pdf')
    expect(text).toContain('报价附件.pdf')
    expect(text).toContain('产品资料')
    expect(text).toContain('报价单')
    wrapper.unmount()
  })

  it('只有本页上传的引用给「移除」，单据来源的行不给', async () => {
    const wrapper = mountPanel()
    await flushPromises()

    const buttons = wrapper.findAll('button').map((b) => b.text())
    expect(buttons.filter((label) => label === '移除')).toHaveLength(1)
    wrapper.unmount()
  })

  it('勾选定版打印自动保存，上传来源单号带当前草稿版本', async () => {
    const wrapper = mountPanel()
    await flushPromises()

    expect(wrapper.findComponent(UploadStub).props('sourceNo')).toBe('P3 V1.0')
    const checkbox = wrapper.findAll('input[type="checkbox"]')[0]
    await checkbox.setValue(true)
    await flushPromises()

    expect(productWorkSpecApi.saveCustomerPrint).toHaveBeenCalledWith(3, 'r1', [100])
    wrapper.unmount()
  })

  it('只读时没有上传入口也没有移除', async () => {
    const wrapper = mountPanel({ readonly: true })
    await flushPromises()

    expect(wrapper.find('.upload-stub').exists()).toBe(false)
    expect(wrapper.text()).not.toContain('移除')
    wrapper.unmount()
  })
})
