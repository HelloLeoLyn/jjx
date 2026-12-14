vi.mock('element-plus/es/components/input-number/style/css', () => ({}))
vi.mock('element-plus/es/components/cascader/style/css', () => ({}))
vi.mock('element-plus/es/components/loading/style/css', () => ({}))
vi.mock('element-plus/es/components/icon/style/css', () => ({}))
vi.mock('element-plus/es/components/tag/style/css', () => ({}))
vi.mock('element-plus/es/components/tooltip/style/css', () => ({}))
vi.mock('element-plus/es/components/scrollbar/style/css', () => ({}))
vi.mock('element-plus/es/components/base/style/css', () => ({}))
vi.mock('element-plus/es/components/form/style/css', () => ({}))
vi.mock('element-plus/es/components/form-item/style/css', () => ({}))
vi.mock('element-plus/es/components/row/style/css', () => ({}))
vi.mock('element-plus/es/components/col/style/css', () => ({}))
vi.mock('element-plus/es/components/select/style/css', () => ({}))
vi.mock('element-plus/es/components/input/style/css', () => ({}))
vi.mock('element-plus/es/components/button/style/css', () => ({}))
vi.mock('element-plus/es/components/option/style/css', () => ({}))
vi.mock('element-plus/es/components/divider/style/css', () => ({}))
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, shallowMount } from '@vue/test-utils'
import { defineComponent, nextTick } from 'vue'
import ProductFormContent from '../ProductFormContent.vue'
import ProductCodeGenerator from '@/components/ProductCodeGenerator/index.vue'

vi.mock('element-plus/es/components/message/style/css', () => ({}))
const api = vi.hoisted(() => ({
  info: vi.fn(), edit: vi.fn(), generateSerialNo: vi.fn(),
  category: { getProductCategoryTree: vi.fn() },
}))
vi.mock('@/api/product', () => ({ productApi: api }))
vi.mock('element-plus', async (importOriginal) => ({
  ...await importOriginal<typeof import('element-plus')>(),
  ElMessage: { error: vi.fn(), success: vi.fn() },
}))

vi.mock('@/components/Selector/CustomerSelector.vue', () => ({ default: { template: '<div />' } }))

const Form = defineComponent({
  props: ['model', 'rules'],
  setup(_, { expose }) {
    expose({ validate: async () => true })
  },
  template: '<div><slot /></div>',
})
// Keep slots visible while replacing Element Plus controls with lightweight shells.
const Slot = { template: '<div><slot /></div>' }
let wrapper: ReturnType<typeof shallowMount>
beforeEach(() => {
  vi.clearAllMocks()
  api.info.mockResolvedValue({ data: {
    productId: 7, customerId: 5, productCode: 'ABC1000MEOO', productName: '产品', productType: '1', customerMaterialNo: 'CM-OLD',
  } })
  api.category.getProductCategoryTree.mockResolvedValue({ data: [] })
  api.edit.mockResolvedValue({})
})
afterEach(() => wrapper?.unmount())

async function open() {
  wrapper = shallowMount(ProductFormContent, { props: { productId: 7 }, global: {
    renderStubDefaultSlot: true,
    stubs: { ProductCodeGenerator: false, ElForm: Form, ElRow: Slot, ElCol: Slot, ElFormItem: Slot },
  } })
  await flushPromises()
  return wrapper.findComponent(ProductCodeGenerator)
}

describe('产品编辑编码', () => {
  it('客户物料号回显并可在产品档案修改提交', async () => {
    await open()
    expect(wrapper.vm.formData.customerMaterialNo).toBe('CM-OLD')
    wrapper.vm.formData.customerMaterialNo = 'CM-NEW'
    await wrapper.vm.handleSubmit()
    expect(api.edit).toHaveBeenCalledWith(expect.objectContaining({ customerMaterialNo: 'CM-NEW' }))
  })
  it('表单校验接受新横线编码与历史格式，拒绝缺段编码', async () => {
    await open()
    const rules = wrapper.findComponent(Form).props('rules') as any
    for (const code of ['YL-1025-PWOO', 'YL1025PWOO', 'YL-1025PWOO']) {
      const callback = vi.fn()
      rules.productCode[1].validator({}, code, callback)
      expect(callback).toHaveBeenCalledWith(undefined)
    }
    const callback = vi.fn()
    rules.productCode[1].validator({}, 'YL--1025-PWOO', callback)
    expect(callback.mock.calls[0][0]).toBeInstanceOf(Error)
  })

  it('恢复原前缀和四位序号，修改结构实时拼码且不取新号', async () => {
    const generator = await open()
    expect(generator.props('customerShort')).toBe('ABC')
    const state = generator.props('state')!
    expect(state.serialNo).toBe('1000')
    expect(wrapper.vm.formData.productCode).toBe('ABC-1000-MEOO')
    state.panelType = 'P'
    state.circuitFeature = 'C'
    await nextTick()
    expect(wrapper.vm.formData.productCode).toBe('ABC-1000-PEOC')
    await wrapper.vm.handleSubmit()
    expect(api.edit).toHaveBeenCalledWith(expect.objectContaining({ productCode: 'ABC-1000-PEOC' }))
    expect(api.generateSerialNo).not.toHaveBeenCalled()
  })

  it('结构缺失时禁止提交旧编码', async () => {
    const generator = await open()
    generator.props('state')!.panelFeature = ''
    await expect(wrapper.vm.handleSubmit()).rejects.toThrow('编码要素不完整')
    expect(api.edit).not.toHaveBeenCalled()
  })

  // dev-20261019-005：产品类型已从表单隐藏，编辑保存不得提交该字段（保留历史值）
  it('编辑保存不提交 productType，表单无产品类型必填项', async () => {
    const generator = await open()
    // 表单不再渲染「产品类型」表单项，也没有对应必选规则（否则保存会被拦）
    expect(wrapper.html()).not.toContain('产品类型')
    expect(wrapper.findComponent(Form).props('rules')).not.toHaveProperty('productType')
    generator.props('state')!.panelType = 'P'
    generator.props('state')!.circuitFeature = 'C'
    await nextTick()
    await (wrapper.vm as any).handleSubmit()
    const payload = api.edit.mock.calls[0][0]
    expect(payload).not.toHaveProperty('productType')
    expect(payload.productName).toBe('产品')
  })
})
