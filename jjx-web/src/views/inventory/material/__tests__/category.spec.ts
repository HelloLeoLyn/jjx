import { beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent } from 'vue'
import { flushPromises, shallowMount } from '@vue/test-utils'
import Category from '../category.vue'

vi.mock('element-plus/es/components/loading/style/css', () => ({}))
vi.mock('element-plus/es/components/message/style/css', () => ({}))
vi.mock('element-plus/es/components/message-box/style/css', () => ({}))
vi.mock('@/components/common-ui/SearchForm.vue', () => ({ default: { template: '<div />' } }))
const mocks = vi.hoisted(() => ({
  tree: vi.fn(),
  requiredFields: vi.fn(),
  saveCategory: vi.fn(),
  success: vi.fn(),
  error: vi.fn(),
  warning: vi.fn(),
}))
vi.mock('@/api/inventory/materialCategory', () => ({
  materialCategoryApi: { getTree: mocks.tree },
}))
vi.mock('@/api/inventory/materialMaster', () => ({
  materialMasterApi: { requiredFields: mocks.requiredFields, saveCategory: mocks.saveCategory },
}))
vi.mock('element-plus', async importOriginal => ({
  ...await importOriginal<typeof import('element-plus')>(),
  ElMessage: { success: mocks.success, error: mocks.error, warning: mocks.warning },
  ElMessageBox: { confirm: vi.fn() },
}))
const Slot = defineComponent({ template: '<div><slot /><slot name="footer" /></div>' })
const Form = defineComponent({
  setup(_, { expose }) { expose({ validate: async () => true, resetFields: () => {} }) },
  template: '<div><slot /></div>',
})
const row = {
  categoryId: 23,
  categoryCode: 'RAW_AUX_PROTECT',
  categoryName: '保护膜',
  parentId: 17,
  categoryLevel: 3,
  modelPrefix: 'PF',
  status: '1',
  remark: '保留备注',
}
const create = () =>
  shallowMount(Category, {
    global: {
      stubs: { ElDialog: Slot, ElForm: Form, ElRow: Slot, ElCol: Slot, ElFormItem: Slot },
      directives: { hasPermi: {}, loading: {} },
    },
  })
const stateOf = (wrapper: ReturnType<typeof create>) => (wrapper.vm as any).$.setupState

beforeEach(() => {
  vi.resetAllMocks()
  mocks.tree.mockResolvedValue({ code: 200, data: [row] })
  mocks.saveCategory.mockResolvedValue({ data: row })
})

describe('物料分类页', () => {
  it('修改分类不再读取或提交公共必填字段，保留分类其他字段', async () => {
    const wrapper = create()
    await flushPromises()
    const state = stateOf(wrapper)
    state.handleUpdate(row)
    await flushPromises()
    expect(mocks.requiredFields).not.toHaveBeenCalled()
    await state.submitForm()
    expect(mocks.saveCategory).toHaveBeenCalledOnce()
    const payload = mocks.saveCategory.mock.calls[0][0]
    expect(payload).toMatchObject({ categoryId: 23, remark: '保留备注', status: 1 })
    expect(payload).not.toHaveProperty('requiredFields')
    expect(state.open).toBe(false)
    wrapper.unmount()
  })

  it('新增分类统一走新模型接口，状态可选正常/停用', async () => {
    const wrapper = create()
    await flushPromises()
    const state = stateOf(wrapper)
    expect(state.statusOptions).toEqual([
      { label: '正常', value: '1' },
      { label: '停用', value: '0' },
    ])
    state.handleAdd()
    Object.assign(state.form, {
      parentId: 16,
      categoryCode: 'SDT',
      categoryName: 'SDT',
      modelPrefix: 'SDT',
      categoryLevel: 3,
      sortOrder: 60,
      status: '0',
    })
    await state.submitForm()
    expect(mocks.saveCategory).toHaveBeenCalledOnce()
    expect(mocks.saveCategory.mock.calls[0][0]).toMatchObject({
      parentId: 16,
      categoryCode: 'SDT',
      status: 0,
    })
    expect(mocks.success).toHaveBeenCalledWith('新增成功')
    expect(state.open).toBe(false)
    wrapper.unmount()
  })

  it('属性配置操作抛出当前分类 ID', async () => {
    const wrapper = create()
    await flushPromises()
    stateOf(wrapper).handleAttributeConfig(row)
    expect(wrapper.emitted('attribute-config')).toEqual([[23]])
    wrapper.unmount()
  })
})
