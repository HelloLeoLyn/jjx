import { beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent } from 'vue'
import { flushPromises, mount } from '@vue/test-utils'
import CategoryConfig from '../category-config.vue'
import CategoryPage from '../category.vue'
import AttributeTemplatePage from '../attribute-template.vue'
import NamingRulePage from '../naming-rule.vue'
import MaterialMasterSettingsPanel from '@/components/inventory/MaterialMasterSettingsPanel.vue'

vi.mock('element-plus/es/components/loading/style/css', () => ({}))
vi.mock('element-plus/es/components/message/style/css', () => ({}))
vi.mock('element-plus/es/components/message-box/style/css', () => ({}))
vi.mock('@/components/common-ui/SearchForm.vue', () => ({ default: { template: '<div />' } }))
vi.mock('@/components/inventory/MaterialMeasurementPolicyEditor.vue', () => ({
  default: { template: '<div />' },
}))
vi.mock('@/components/inventory/MaterialRuleApplicationDialog.vue', () => ({
  default: { template: '<div />' },
}))

const mocks = vi.hoisted(() => ({
  getTree: vi.fn(),
  categories: vi.fn(),
  dictionaries: vi.fn(),
  requiredFields: vi.fn(),
  saveCategory: vi.fn(),
  template: vi.fn(),
  saveTemplateFields: vi.fn(),
  savePattern: vi.fn(),
  specPreview: vi.fn(),
  fieldOptions: vi.fn(),
  previewNaming: vi.fn(),
  detail: vi.fn(),
}))
vi.mock('@/api/inventory/materialCategory', () => ({
  materialCategoryApi: { getTree: mocks.getTree, delete: vi.fn(), add: vi.fn() },
}))
vi.mock('@/api/inventory/materialMaster', () => ({
  materialMasterApi: {
    categories: mocks.categories,
    dictionaries: mocks.dictionaries,
    requiredFields: mocks.requiredFields,
    saveCategory: mocks.saveCategory,
    template: mocks.template,
    saveTemplateFields: mocks.saveTemplateFields,
    savePattern: mocks.savePattern,
    specPreview: mocks.specPreview,
    fieldOptions: mocks.fieldOptions,
    previewNaming: mocks.previewNaming,
    detail: mocks.detail,
  },
}))
vi.mock('element-plus', async (importOriginal) => {
  const actual = await importOriginal<typeof import('element-plus')>()
  return {
    ...actual,
    ElMessage: { success: vi.fn(), error: vi.fn(), warning: vi.fn() },
    ElMessageBox: { confirm: vi.fn() },
  }
})

const Slot = defineComponent({ template: '<div><slot name="header" /><slot /></div>' })
const Button = defineComponent({
  emits: ['click'],
  template: '<button @click="$emit(\'click\')"><slot /></button>',
})
const Tabs = defineComponent({ template: '<div class="tabs-stub"><slot /></div>' })
const TabPane = defineComponent({
  props: ['name', 'label', 'lazy'],
  template: '<section :data-tab="name" :data-label="label"><slot /></section>',
})
const stubs = {
  ElTabs: Tabs,
  ElTabPane: TabPane,
  ElCard: Slot,
  ElButton: Button,
  ElTable: { template: '<div class="table-stub" />' },
  ElTableColumn: true,
  ElForm: Slot,
  ElFormItem: Slot,
  ElRow: Slot,
  ElCol: Slot,
  ElDialog: Slot,
  ElTreeSelect: Slot,
  ElInput: Slot,
  ElInputNumber: Slot,
  ElSelect: Slot,
  ElOption: true,
  ElTooltip: Slot,
  ElCheckbox: Slot,
  ElAlert: true,
  ElSwitch: true,
  ElDivider: Slot,
  ElRadioGroup: Slot,
  ElRadioButton: Slot,
  ElEmpty: true,
}

const category = {
  categoryId: 2,
  categoryCode: 'RAW_AUX_ELECTRONIC',
  categoryName: '电子元件',
  pathName: '原材料/电子元件',
  parentId: 1,
  categoryLevel: 3,
  modelPrefix: 'EC',
  status: '1',
  sortOrder: 0,
}

function create() {
  return mount(CategoryConfig, {
    global: {
      stubs,
      directives: { hasPermi: {}, loading: {} },
    },
  })
}
const stateOf = (wrapper: ReturnType<typeof create>) => (wrapper.vm as any).$.setupState

beforeEach(() => {
  vi.clearAllMocks()
  mocks.getTree.mockResolvedValue({ code: 200, data: [category] })
  mocks.categories.mockResolvedValue({ data: [category] })
  mocks.dictionaries.mockResolvedValue({ data: {} })
  mocks.requiredFields.mockResolvedValue({
    data: { material_grade: false, model: false, color: false, specification: false, brand: false },
  })
  mocks.specPreview.mockResolvedValue({ data: { samples: [] } })
  mocks.previewNaming.mockResolvedValue({ data: { samples: [] } })
  mocks.fieldOptions.mockResolvedValue({ data: [] })
})

describe('物料品类配置路由页', () => {
  it('三个页签按顺序渲染，默认只挂载原分类页且只发一次分类请求', async () => {
    const wrapper = create()
    await flushPromises()
    expect(
      wrapper.findAll('.category-config-tabs [data-tab]').map((tab) => tab.attributes('data-tab'))
    ).toEqual(['category', 'template', 'naming'])
    expect(
      wrapper.findAll('.category-config-tabs [data-tab]').map((tab) => tab.attributes('data-label'))
    ).toEqual(['分类', '属性模板', '命名与规格'])
    expect(wrapper.findComponent(CategoryPage).exists()).toBe(true)
    expect(wrapper.findComponent(AttributeTemplatePage).exists()).toBe(false)
    expect(wrapper.findComponent(NamingRulePage).exists()).toBe(false)
    expect(mocks.getTree).toHaveBeenCalledTimes(1)
    expect(mocks.categories).not.toHaveBeenCalled()
    expect(mocks.dictionaries).not.toHaveBeenCalled()
    const labels = wrapper.findAll('button').map((button) => button.text())
    expect(labels).toEqual(expect.arrayContaining(['新增', '修改', '删除', '刷新']))
    wrapper.unmount()
  })

  it('切到属性模板/命名与规格时复用原组件，页签往返不销毁实例、不重复请求', async () => {
    const wrapper = create()
    await flushPromises()
    const state = stateOf(wrapper)
    const categoryUid = wrapper.findComponent(CategoryPage).vm.$.uid

    state.activeTab = 'template'
    await flushPromises()
    expect(wrapper.findComponent(AttributeTemplatePage).exists()).toBe(true)
    expect(wrapper.findComponent(NamingRulePage).exists()).toBe(false)
    const templateUid = wrapper.findComponent(AttributeTemplatePage).vm.$.uid
    const templatePanel = wrapper.findComponent(MaterialMasterSettingsPanel)
    expect(templatePanel.props('singleSection')).toBe(true)
    expect(templatePanel.props('initialTab')).toBe('template')
    expect(templatePanel.props('focusSection')).toBe('template')
    expect(wrapper.text()).toContain('属性模板')
    expect(wrapper.text()).toContain('按末级品类维护属性字段')
    expect(mocks.categories).toHaveBeenCalledTimes(1)
    expect(mocks.dictionaries).toHaveBeenCalledTimes(1)

    state.activeTab = 'naming'
    await flushPromises()
    expect(wrapper.findComponent(NamingRulePage).exists()).toBe(true)
    expect(wrapper.findComponent(AttributeTemplatePage).exists()).toBe(true)
    const namingUid = wrapper.findComponent(NamingRulePage).vm.$.uid
    const namingPanel = wrapper
      .findAllComponents(MaterialMasterSettingsPanel)
      .find((panel) => panel.props('focusSection') === 'naming')
    expect(namingPanel).toBeTruthy()
    expect(namingPanel!.props('singleSection')).toBe(true)
    expect(namingPanel!.props('initialTab')).toBe('template')
    expect(wrapper.text()).toContain('命名规则')
    expect(wrapper.text()).toContain('勾选参与命名的字段并按顺序拼装')
    expect(mocks.categories).toHaveBeenCalledTimes(2)
    expect(mocks.dictionaries).toHaveBeenCalledTimes(2)

    state.activeTab = 'template'
    await flushPromises()
    state.activeTab = 'naming'
    await flushPromises()
    state.activeTab = 'category'
    await flushPromises()
    expect(wrapper.findComponent(AttributeTemplatePage).vm.$.uid).toBe(templateUid)
    expect(wrapper.findComponent(NamingRulePage).vm.$.uid).toBe(namingUid)
    expect(wrapper.findComponent(CategoryPage).vm.$.uid).toBe(categoryUid)
    expect(mocks.getTree).toHaveBeenCalledTimes(1)
    expect(mocks.categories).toHaveBeenCalledTimes(2)
    expect(mocks.dictionaries).toHaveBeenCalledTimes(2)
    wrapper.unmount()
  })
})
