import { beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent } from 'vue'
import { flushPromises, mount } from '@vue/test-utils'
import AttributeConfig from '../attribute-config.vue'

vi.mock('element-plus/es/components/loading/style/css', () => ({}))
vi.mock('element-plus/es/components/message/style/css', () => ({}))
const api = vi.hoisted(() => ({
  categories: vi.fn(),
  requiredFields: vi.fn(),
  saveRequiredFields: vi.fn(),
  saveColorMulti: vi.fn(),
}))
vi.mock('@/api/inventory/materialMaster', () => ({ materialMasterApi: api }))
vi.mock('@/components/inventory/MaterialMasterSettingsPanel.vue', async () => {
  const { defineComponent: define } = await import('vue')
  return {
    default: define({
      name: 'MaterialMasterSettingsPanel',
      props: { singleSection: Boolean, initialTab: String, lockedCategoryId: Number },
      template:
        '<div data-test="settings-panel" :data-locked-category-id="lockedCategoryId" :data-single-section="String(singleSection)" :data-initial-tab="initialTab" />',
    }),
  }
})
vi.mock('element-plus', async importOriginal => {
  const actual = await importOriginal<typeof import('element-plus')>()
  return {
    ...actual,
    ElMessage: { success: vi.fn(), error: vi.fn(), warning: vi.fn() },
  }
})

const Slot = defineComponent({ template: '<div><slot name="header" /><slot /></div>' })
const FormItem = defineComponent({
  props: ['label'],
  template: '<div class="form-item"><span class="form-label">{{ label }}</span><slot /></div>',
})
const Button = defineComponent({
  emits: ['click'],
  template: '<button @click="$emit(\'click\')"><slot /></button>',
})
const Checkbox = defineComponent({
  props: { modelValue: Boolean, disabled: Boolean },
  emits: ['update:modelValue'],
  template:
    '<label class="checkbox"><input type="checkbox" :checked="modelValue" :disabled="disabled" @change="$emit(\'update:modelValue\', $event.target.checked)" /><slot /></label>',
})
const Alert = defineComponent({
  props: ['title', 'type'],
  template: '<div class="alert" :data-type="type">{{ title }}</div>',
})
const stubs = {
  ElCard: Slot,
  ElForm: Slot,
  ElFormItem: FormItem,
  ElButton: Button,
  ElCheckbox: Checkbox,
  ElAlert: Alert,
}

const parent = {
  categoryId: 17,
  categoryCode: 'RAW_AUX',
  categoryName: '辅材',
  parentId: 13,
  categoryLevel: 2,
  pathName: '原材料/辅材',
  materialType: 'RAW',
  selectable: false,
  status: 1,
}
const leaf = {
  categoryId: 23,
  categoryCode: 'RAW_AUX_PROTECT',
  categoryName: '保护膜',
  parentId: 17,
  categoryLevel: 3,
  pathName: '原材料/辅材/保护膜',
  materialType: 'RAW',
  selectable: true,
  status: 1,
}
const requiredFields = {
  material_grade: true,
  model: false,
  color: false,
  specification: true,
  brand: false,
}

const create = (categoryId = 23) =>
  mount(AttributeConfig, {
    props: { categoryId },
    global: { stubs, directives: { loading: {} } },
  })
const stateOf = (wrapper: ReturnType<typeof create>) => (wrapper.vm as any).$.setupState

beforeEach(() => {
  vi.clearAllMocks()
  api.categories.mockResolvedValue({ data: [parent, leaf] })
  api.requiredFields.mockResolvedValue({ data: { ...requiredFields } })
  api.saveRequiredFields.mockResolvedValue({ data: null })
  api.saveColorMulti.mockResolvedValue({ data: null })
})

describe('物料属性配置页', () => {
  it('末级分类：显示分类信息、五个公共必填开关，并以固定分类挂载私有属性与命名规格面板', async () => {
    const wrapper = create(23)
    await flushPromises()
    expect(api.categories).toHaveBeenCalledWith(true)
    expect(api.requiredFields).toHaveBeenCalledWith(23)
    expect(wrapper.text()).toContain('属性配置')
    expect(wrapper.text()).toContain('原材料/辅材/保护膜')
    expect(wrapper.text()).toContain('RAW_AUX_PROTECT')
    expect(wrapper.findAll('.checkbox').map((node) => node.text())).toEqual([
      '材质',
      '型号',
      '颜色',
      '规格',
      '品牌',
      '允许颜色多选（最多 5 个）',
    ])
    expect(stateOf(wrapper).requiredFields).toEqual(requiredFields)
    const panel = wrapper.get('[data-test="settings-panel"]')
    expect(panel.attributes('data-locked-category-id')).toBe('23')
    expect(panel.attributes('data-single-section')).toBe('true')
    expect(panel.attributes('data-initial-tab')).toBe('template')
    expect(wrapper.find('.alert[data-type="warning"]').exists()).toBe(false)
    wrapper.unmount()
  })

  it('公共属性单独保存：提交五个布尔值且不改动私有属性面板', async () => {
    const wrapper = create(23)
    await flushPromises()
    const state = stateOf(wrapper)
    state.requiredFields.color = true
    state.requiredFields.brand = true
    await state.savePublicAttributes()
    expect(api.saveRequiredFields).toHaveBeenCalledExactlyOnceWith(23, {
      ...requiredFields,
      color: true,
      brand: true,
    })
    expect(api.saveColorMulti).toHaveBeenCalledWith(23, false)
    expect(state.savingRequired).toBe(false)
    wrapper.unmount()
  })

  it('颜色多选开关随品类配置读取和保存', async () => {
    api.categories.mockResolvedValueOnce({ data: [parent, { ...leaf, colorMulti: true }] })
    const wrapper = create(23)
    await flushPromises()
    const state = stateOf(wrapper)
    expect(state.colorMulti).toBe(true)
    state.colorMulti = false
    await state.savePublicAttributes()
    expect(api.saveColorMulti).toHaveBeenCalledWith(23, false)
    wrapper.unmount()
  })

  it('公共属性读取失败时禁止保存，避免用默认值覆盖已有配置', async () => {
    api.requiredFields.mockRejectedValueOnce(new Error('读取失败'))
    const wrapper = create(23)
    await flushPromises()
    const state = stateOf(wrapper)
    expect(state.requiredLoaded).toBe(false)
    expect(wrapper.text()).toContain('读取失败')
    await state.savePublicAttributes()
    expect(api.saveRequiredFields).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('非末级分类：公共属性仍可保存，私有属性与命名规格只显示提示而不挂载配置面板', async () => {
    const wrapper = create(17)
    await flushPromises()
    expect(wrapper.find('[data-test="settings-panel"]').exists()).toBe(false)
    expect(wrapper.text()).toContain('私有属性与命名/规格规则只能在末级分类配置')
    const state = stateOf(wrapper)
    state.requiredFields.model = true
    await state.savePublicAttributes()
    expect(api.saveRequiredFields).toHaveBeenCalledWith(17, expect.objectContaining({ model: true }))
    wrapper.unmount()
  })

  it('分类不存在时不加载公共属性，也不挂载私有属性面板', async () => {
    const wrapper = create(999)
    await flushPromises()
    expect(api.requiredFields).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('分类不存在或已停用')
    expect(wrapper.find('[data-test="settings-panel"]').exists()).toBe(false)
    wrapper.unmount()
  })

  it('返回分类列表按钮抛出 back', async () => {
    const wrapper = create(23)
    await flushPromises()
    const button = wrapper.findAll('button').find((node) => node.text().includes('返回分类列表'))
    expect(button).toBeTruthy()
    await button!.trigger('click')
    expect(wrapper.emitted('back')).toHaveLength(1)
    wrapper.unmount()
  })
})
