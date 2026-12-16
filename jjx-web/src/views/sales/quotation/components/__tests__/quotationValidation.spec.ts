vi.mock('element-plus/es/components/base/style/css', () => ({}))
vi.mock('element-plus/es/components/select/style/css', () => ({}))
vi.mock('element-plus/es/components/option/style/css', () => ({}))
vi.mock('element-plus/es/components/form/style/css', () => ({}))
vi.mock('element-plus/es/components/form-item/style/css', () => ({}))
vi.mock('element-plus/es/components/input/style/css', () => ({}))
vi.mock('element-plus/es/components/input-number/style/css', () => ({}))
vi.mock('element-plus/es/components/date-picker/style/css', () => ({}))
vi.mock('element-plus/es/components/button/style/css', () => ({}))
vi.mock('element-plus/es/components/dialog/style/css', () => ({}))
vi.mock('element-plus/es/components/divider/style/css', () => ({}))
vi.mock('element-plus/es/components/table/style/css', () => ({}))
vi.mock('element-plus/es/components/table-column/style/css', () => ({}))
vi.mock('element-plus/es/components/radio-group/style/css', () => ({}))
vi.mock('element-plus/es/components/radio/style/css', () => ({}))
vi.mock('element-plus/es/components/row/style/css', () => ({}))
vi.mock('element-plus/es/components/col/style/css', () => ({}))
vi.mock('element-plus/es/components/message/style/css', () => ({}))
vi.mock('element-plus/es/components/tooltip/style/css', () => ({}))
vi.mock('element-plus/es/components/scrollbar/style/css', () => ({}))

import { afterEach, describe, expect, it, vi } from 'vitest'
import { mount, flushPromises, DOMWrapper } from '@vue/test-utils'
import { reactive, ref, nextTick } from 'vue'
import { ElMessage } from 'element-plus'
vi.mock('@/components/Selector/CustomerSelector.vue', () => ({ default: { template: '<input aria-label="客户" />' } }))
vi.mock('@/components/attachment/AttachmentUpload.vue', () => ({ default: { template: '<div />' } }))
vi.mock('@/components/ProductDraftDialog/index.vue', () => ({ default: { name: 'ProductDraftDialog', props: ['modelValue', 'customerShort', 'serialRequests'], emits: ['update:modelValue', 'confirm'], template: '<div />' } }))
vi.mock('@/api/sales/quotation', () => ({ quotationApi: { getExchangeRate: vi.fn() } }))
vi.mock('@/api/product', () => ({ productApi: { search: vi.fn().mockResolvedValue({ data: [] }) } }))
vi.mock('@/api/sales/customer', () => ({ customerApi: { getCustomer: vi.fn().mockResolvedValue({ data: { customerShortName: 'ABC' } }) } }))
import QuotationFormDialog from '../QuotationFormDialog.vue'
import AttachmentManager from '@/components/attachment/AttachmentManager.vue'
const wrappers: any[] = []
afterEach(() => { wrappers.forEach(w => w.unmount()); wrappers.length = 0; document.body.innerHTML = ''; vi.restoreAllMocks() })
function setup(type = 1, editing = false) {
  const form = reactive({ quotationType: type, quotationId: editing ? 10 : undefined, customerId: null as number | null, quotationDate: '', validUntil: '', currency: '', discountAmount: 0, subtotalAmount: 10, taxRate: 0, taxAmount: 0, shippingFee: 0, totalAmount: 10, finalAmount: 10, items: [{ productCode: '', productName: '', quantity: null as number | null, unitPrice: 0 }] })
  const pending = ref<any[]>([{ attachmentId: 7, fileName: '图纸.pdf' }])
  const session = {
    pending, refs: ref([]), refRows: ref([]), legacyOnlyRows: ref([]), traceOnlyRows: ref([]),
    documentTypes: ref([]), ownerships: ref([{ key: 'row:P1', label: '产品一' }, { key: 'row:P2', label: '产品二' }]),
    canEdit: ref(true), canSave: ref(false), saving: ref(false), savingRefIds: ref(new Set()),
    dirtyCount: ref(0), error: ref(''), traceLoading: ref(false), traceError: ref(''), edits: {},
    loadDocumentTypes: vi.fn(), persist: vi.fn(), hasEdit: () => false,
  }
  const wrapper = mount(QuotationFormDialog, { attachTo: document.body, props: {
    modelValue: true, title: editing ? '修改报价单' : '新增报价单', formData: form,
    currencyOptions: [{ value: 'CNY', label: '人民币' }], session: session as any,
  } })
  wrappers.push(wrapper); return { wrapper, form, pending }
}
async function save(wrapper: any) {
  const button = wrapper.findAllComponents({ name: 'ElButton' }).find((b: any) => b.text().replace(/\s/g, '') === '保存')
  await button.trigger('click'); await flushPromises()
}
describe.each([[1, false], [1, true], [2, false], [2, true]] as const)('报价类型%s 编辑%s 完整保存校验', (type, editing) => {
  it('一次列全错误、不提交、聚焦首错；修正后清单消失且仅提交一次', async () => {
    const errorToast = vi.spyOn(ElMessage, 'error')
    const { wrapper, form, pending } = setup(type, editing); await flushPromises()
    expect(new DOMWrapper(document.body).find('.validation-summary').exists()).toBe(false); await save(wrapper)
    expect(new DOMWrapper(document.body).findAll('.validation-summary li')).toHaveLength(8)
    expect(wrapper.emitted('submit')).toBeUndefined()
    expect(errorToast).toHaveBeenCalledWith({
      message: '请检查表单：请选择客户',
      offset: Math.max(80, Math.round(window.innerHeight * 0.35)),
      duration: 4000, grouping: true,
    })
    expect(document.activeElement?.getAttribute('aria-label')).toBe('客户')
    expect(form.items).toHaveLength(1); expect(pending.value).toHaveLength(1)
    form.customerId = 1; form.quotationDate = '2026-12-02'; form.validUntil = '2027-01-01'; form.currency = 'CNY'
    Object.assign(form.items[0], { productCode: 'P1', productName: '产品', quantity: 1, unitPrice: 10 })
    await nextTick(); expect(new DOMWrapper(document.body).findAll('.validation-summary li')).toHaveLength(1)
    pending.value[0].documentType = 'DRAWING'; await nextTick()
    expect(new DOMWrapper(document.body).find('.validation-summary').exists()).toBe(false); await save(wrapper)
    expect(wrapper.emitted('submit')).toHaveLength(1)
  })
  it('纯空格产品信息保存时提示并阻止提交，填写后可保存', async () => {
    const { wrapper, form, pending } = setup(type, editing)
    const errorToast = vi.spyOn(ElMessage, 'error')
    Object.assign(form, { customerId: 1, quotationDate: '2026-12-02', validUntil: '2027-01-01', currency: 'CNY' })
    Object.assign(form.items[0], { productCode: '   ', productName: '　 ', quantity: 1, unitPrice: 10 })
    pending.value = []
    await flushPromises(); await save(wrapper)
    expect(wrapper.emitted('submit')).toBeUndefined()
    expect(new DOMWrapper(document.body).findAll('.validation-summary li')).toHaveLength(1)
    expect(errorToast).toHaveBeenLastCalledWith(expect.objectContaining({ message: '请检查表单：第1行：请选择或生成产品编码' }))
    Object.assign(form.items[0], { productCode: ' P1 ', productName: ' 产品 ' })
    await nextTick()
    expect(new DOMWrapper(document.body).find('.validation-summary').exists()).toBe(false)
    await save(wrapper)
    expect(wrapper.emitted('submit')).toHaveLength(1)
  })
  it.each([10, 11])('折扣%s导致金额非正时阻止保存并定位折扣，改正后可保存', async (discount) => {
    const { wrapper, form, pending } = setup(type, editing)
    const errorToast = vi.spyOn(ElMessage, 'error')
    Object.assign(form, { customerId: 1, quotationDate: '2026-12-02', validUntil: '2027-01-01', currency: 'CNY' })
    Object.assign(form.items[0], { productCode: 'P1', productName: '产品', quantity: 1, unitPrice: 10, amount: 10 })
    pending.value = []
    await flushPromises()
    const discountField = new DOMWrapper(document.body).find('[data-validation-target="discountAmount"]')
    const input = discountField.find('input')
    await input.setValue(discount)
    await input.trigger('change')
    await save(wrapper)
    expect(form.finalAmount).toBe(10 - discount)
    expect(wrapper.emitted('submit')).toBeUndefined()
    expect(new DOMWrapper(document.body).findAll('.validation-summary li')).toHaveLength(1)
    expect(discountField.classes()).toContain('is-error')
    expect(document.activeElement).toBe(input.element)
    expect(errorToast).toHaveBeenLastCalledWith(expect.objectContaining({
      message: '请检查表单：折扣后最终金额必须大于0，请减少折扣金额',
    }))
    await new DOMWrapper(document.body).find('.validation-summary button').trigger('click')
    expect(document.activeElement).toBe(input.element)
    await input.setValue(9)
    await input.trigger('change')
    await nextTick()
    expect(form.finalAmount).toBe(1)
    expect(new DOMWrapper(document.body).find('.validation-summary').exists()).toBe(false)
    await save(wrapper)
    expect(wrapper.emitted('submit')).toHaveLength(1)
  })
})
it('错误清单能定位删行后的实际数量控件', async () => {
  const { wrapper, form, pending } = setup()
  form.customerId = 1; form.quotationDate = '2026-12-02'; form.validUntil = '2027-01-01'; form.currency = 'CNY'
  Object.assign(form.items[0], { productCode: 'P1', productName: '产品', quantity: 1, unitPrice: 10 })
  form.items.push({ productCode: 'P2', productName: '产品二', quantity: null, unitPrice: 10 }); pending.value = []
  await flushPromises(); await save(wrapper); form.items.shift(); await nextTick()
  const error = new DOMWrapper(document.body).find('.validation-summary button'); expect(error.text()).toBe('第1行：数量必须大于0')
  await error.trigger('click'); await flushPromises()
  expect(document.activeElement).toBe(new DOMWrapper(document.body).find('[data-validation-target$="-quantity"] input').element)
})
it('请求处理中不重复提交，重新打开清除上次错误清单', async () => {
  const { wrapper } = setup()
  await flushPromises()
  await wrapper.setProps({ saving: true })
  await save(wrapper)
  expect(wrapper.emitted('submit')).toBeUndefined()
  expect(new DOMWrapper(document.body).find('.validation-summary').exists()).toBe(false)
  await wrapper.setProps({ saving: false })
  await save(wrapper)
  expect(new DOMWrapper(document.body).find('.validation-summary').exists()).toBe(true)
  await wrapper.setProps({ modelValue: false })
  await wrapper.setProps({ modelValue: true })
  await flushPromises()
  expect(new DOMWrapper(document.body).find('.validation-summary').exists()).toBe(false)
})

it('附件被归属筛选隐藏时，报价清单点击显示目标并聚焦类型；删除后定位不串行', async () => {
  const { wrapper, form, pending } = setup()
  form.customerId = 1; form.quotationDate = '2026-12-02'; form.validUntil = '2027-01-01'; form.currency = 'CNY'
  Object.assign(form.items[0], { productCode: 'P1', productName: '产品', quantity: 1, unitPrice: 10 })
  pending.value = [
    { attachmentId: 7, fileName: '图纸一.pdf', ownershipKey: 'row:P1' },
    { attachmentId: 8, fileName: '图纸二.pdf', ownershipKey: 'row:P2' },
  ]
  await flushPromises()
  const manager = wrapper.findComponent(AttachmentManager)
  const filter = manager.findComponent({ name: 'ElSelect' })
  filter.vm.$emit('update:modelValue', 'row:P1'); await nextTick()
  expect(manager.find('[data-attachment-type-target="pending:8"]').exists()).toBe(false)
  await save(wrapper)
  const links = new DOMWrapper(document.body).findAll('.validation-summary button')
  await links.find(link => link.text().includes('图纸二.pdf'))!.trigger('click')
  await flushPromises()
  const target = manager.find('[data-attachment-type-target="pending:8"]')
  expect(target.exists()).toBe(true)
  expect(document.activeElement).toBe(target.find('input').element)
  expect(target.text()).toContain('图纸二.pdf')
  pending.value.shift(); await nextTick()
  expect(new DOMWrapper(document.body).findAll('.validation-summary li')).toHaveLength(1)
  expect(await manager.vm.focusAttachment(7)).toBe(false)
  expect(await manager.vm.focusAttachment(8)).toBe(true)
  expect(document.activeElement).toBe(manager.find('[data-attachment-type-target="pending:8"] input').element)
  pending.value[0].documentType = 'DRAWING'; await nextTick()
  expect(manager.find('.am-type-error-message').exists()).toBe(false)
})

it('行内新建产品回填产品名称与草稿，不再要求手工填名称', async () => {
  const { wrapper, form, pending } = setup()
  form.customerId = 1; pending.value = []
  await flushPromises()
  const createButton = new DOMWrapper(document.body).findAll('button').find((b) => b.text() === '新建产品')
  expect(createButton).toBeTruthy()
  await createButton!.trigger('click')
  await flushPromises()
  const dialog = wrapper.findComponent({ name: 'ProductDraftDialog' })
  expect(dialog.exists()).toBe(true)
  expect(dialog.props('modelValue')).toBe(true)
  dialog.vm.$emit('confirm', {
    productCode: 'ABC-010-MEOO', productName: '', serialNo: '010',
    panelType: 'M', panelFeature: 'E', circuitType: 'O', circuitFeature: 'O',
    customerMaterialNo: 'CM-1', specJson: '{"width":"10"}',
  } as any)
  await nextTick()
  expect(form.items[0].productId).toBeUndefined()
  expect(form.items[0].productCode).toBe('ABC-010-MEOO')
  expect(form.items[0].productName).toBe('ABC-010-MEOO')
  expect(form.items[0].productDraft).toMatchObject({ productCode: 'ABC-010-MEOO', customerMaterialNo: 'CM-1' })
  expect(form.items[0].serialNo).toBe('010')
})
it('选择已有产品带出档案名称并清掉新建草稿参数', async () => {
  const { wrapper, form, pending } = setup()
  form.customerId = 1; pending.value = []
  Object.assign(form.items[0], { productCode: 'ABC-010-MEOO', productName: '预览', productDraft: { productCode: 'ABC-010-MEOO' } })
  await flushPromises()
  // ProductSelector 在表格内：直接对其触发 change，验证回填口径
  const productSelectors = wrapper.findAllComponents({ name: 'ProductSelector' })
  const ps = productSelectors.find((c) => c.props('valueType') === 'productCode')
  expect(ps).toBeTruthy()
  ps!.vm.$emit('change', 'P1', { productId: 20, productCode: 'P1', productName: '已有产品', customerMaterialNo: 'CM-9', specJson: '{"w":1}' })
  await nextTick()
  expect(form.items[0].productId).toBe(20)
  expect(form.items[0].productCode).toBe('P1')
  expect(form.items[0].productName).toBe('已有产品')
  expect(form.items[0].productDraft).toBeUndefined()
})