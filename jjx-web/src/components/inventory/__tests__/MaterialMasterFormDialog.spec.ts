vi.mock('element-plus/es/components/alert/style/css', () => ({}))
vi.mock('element-plus/es/components/base/style/css', () => ({}))
vi.mock('element-plus/es/components/button/style/css', () => ({}))
vi.mock('element-plus/es/components/checkbox/style/css', () => ({}))
vi.mock('element-plus/es/components/col/style/css', () => ({}))
vi.mock('element-plus/es/components/collapse/style/css', () => ({}))
vi.mock('element-plus/es/components/collapse-item/style/css', () => ({}))
vi.mock('element-plus/es/components/dialog/style/css', () => ({}))
vi.mock('element-plus/es/components/divider/style/css', () => ({}))
vi.mock('element-plus/es/components/form/style/css', () => ({}))
vi.mock('element-plus/es/components/form-item/style/css', () => ({}))
vi.mock('element-plus/es/components/input/style/css', () => ({}))
vi.mock('element-plus/es/components/input-number/style/css', () => ({}))
vi.mock('element-plus/es/components/option/style/css', () => ({}))
vi.mock('element-plus/es/components/row/style/css', () => ({}))
vi.mock('element-plus/es/components/select/style/css', () => ({}))
vi.mock('element-plus/es/components/skeleton/style/css', () => ({}))
vi.mock('element-plus/es/components/switch/style/css', () => ({}))
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent } from 'vue'
import { flushPromises, mount, shallowMount } from '@vue/test-utils'
import MaterialMasterFormDialog from '../MaterialMasterFormDialog.vue'
import MaterialFormDialog from '../MaterialFormDialog.vue'
import WarehouseSelector from '@/components/Selector/WarehouseSelector.vue'
import type { MaterialMasterConfiguration } from '@/types/inventory/materialMaster'

const mocks = vi.hoisted(() => ({
  categories: vi.fn(),
  dictionaries: vi.fn(),
  configuration: vi.fn(),
  requiredFields: vi.fn(),
  renderSpec: vi.fn(),
  renderNaming: vi.fn(),
  info: vi.fn(),
  confirm: vi.fn(),
  hasPermission: vi.fn(),
  renderModel: vi.fn(),
  checkModel: vi.fn(),
  detail: vi.fn(),
  save: vi.fn(),
  tags: vi.fn(),
  success: vi.fn(),
  error: vi.fn(),
  warning: vi.fn(),
  measurementPreview: vi.fn(),
  warehouses: vi.fn(),
}))
vi.mock('@/composables/usePermission', () => ({ usePermission: () => ({ hasPermission: mocks.hasPermission }) }))
vi.mock('@/api/inventory/materialMaster', () => ({ materialMasterApi: mocks }))
vi.mock('@/api/inventory/warehouse', () => ({ warehouseApi: { getAllEnabled: mocks.warehouses } }))
vi.mock('@/api/inventory/measurement', () => ({ materialMeasurementApi: { preview: mocks.measurementPreview } }))
vi.mock('@/api/inventory/material', () => ({ materialApi: { getTags: mocks.tags, search: vi.fn() } }))
vi.mock('element-plus', async (importOriginal) => ({
  ...await importOriginal<typeof import('element-plus')>(),
  ElMessage: { success: mocks.success, error: mocks.error, warning: mocks.warning, info: mocks.info },
  ElMessageBox: { confirm: mocks.confirm },
}))
const Slot = defineComponent({ template: '<div><slot /><slot name="footer" /></div>' })
const Select = defineComponent({
  props: ['modelValue'],
  emits: ['change', 'update:modelValue'],
  template: '<div><slot /></div>',
})
const Input = defineComponent({
  inheritAttrs: false,
  props: ['modelValue'],
  emits: ['update:modelValue', 'input'],
  template:
    '<input v-bind="$attrs" :value="modelValue" @input="$emit(\'update:modelValue\', $event.target.value); $emit(\'input\', $event.target.value)" /><slot name="append" />',
})
const Button = defineComponent({
  props: ['disabled'],
  emits: ['click'],
  template: '<button :disabled="disabled" @click="$emit(\'click\')"><slot /></button>',
})
const config = (id: number, name: string): MaterialMasterConfiguration => ({
  category: {
    categoryId: id,
    categoryCode: `CAT_${id}`,
    categoryName: name,
    parentId: 1,
    categoryLevel: 3,
    materialType: 'R',
    pathName: `原材料/${name}`,
    selectable: true,
  },
  path: [
    {
      categoryId: 1,
      categoryCode: 'RAW',
      categoryName: '原材料',
      parentId: 0,
      categoryLevel: 1,
      materialType: 'R',
      pathName: '原材料',
      selectable: false,
    },
  ],
  template: { templateId: id, templateCode: `TPL_${id}`, templateName: name, status: 1 },
  schema: {
    version: 1,
    meta_options: ['PC'],
    default_meta: 'PC',
    default_form: 'FILM',
    default_unit: 'M',
    fields: [],
  },
})
const create = (props: { scope?: 'INK' | 'INVENTORY'; quickInk?: boolean; materialId?: number; copyFromId?: number; fromBom?: boolean; readonly?: boolean; presetData?: { materialName?: string; specification?: string; unit?: string; supplierId?: number; supplierName?: string; materialMeta?: string } } = {}) =>
  mount(MaterialMasterFormDialog, {
    props: { modelValue: true, ...props },
    global: {
      stubs: {
        ElDialog: Slot,
        ElForm: Slot,
        ElFormItem: Slot,
        ElRow: Slot,
        ElCol: Slot,
        ElCollapse: Slot,
        ElCollapseItem: Slot,
        ElSelect: Select,
        ElInput: Input,
        ElButton: Button,
        ElDivider: Slot,
        ElCheckbox: Slot,
        ElInputNumber: true,
        ElOption: true,
        ElSwitch: true,
        ElSkeleton: true,
        ElAlert: true,
        MaterialAttributeFields: true,
        SupplierSelector: true,
        MaterialSelector: defineComponent({
          name: 'MaterialSelector',
          props: ['materialId', 'materialName', 'materialCode', 'specification', 'allowCreate', 'materialMeta', 'showMaterialCode', 'size', 'clearable', 'disabled', 'placeholder'],
          emits: ['select', 'clear'],
          template: '<div data-test="reference-material" />',
        }),
      },
    },
  })

beforeEach(() => {
  vi.resetAllMocks()
  mocks.hasPermission.mockReturnValue(true)
  mocks.warehouses.mockResolvedValue({ data: [
    { warehouseId: 102, warehouseCode: 'WH-RAW', warehouseName: '原料仓', status: '1' },
    { warehouseId: 103, warehouseCode: 'WH-INK', warehouseName: '油墨仓', status: '1' },
    { warehouseId: 104, warehouseCode: 'WH-SEMI', warehouseName: '半成品仓', status: '1' },
    { warehouseId: 101, warehouseCode: 'WH-FG', warehouseName: '成品仓', status: '1' },
  ] })
  mocks.confirm.mockResolvedValue(undefined)
  mocks.renderNaming.mockResolvedValue({ data: '当前规则名称' })
  mocks.categories.mockResolvedValue({
    data: [config(2, 'PC').category, config(3, 'PET').category],
  })
  mocks.dictionaries.mockResolvedValue({
    data: { material_meta: [{ code: 'PC', label: 'PC' }], unit: [{ code: 'M', label: '米' }] },
  })
  mocks.tags.mockResolvedValue({ data: [] })
  mocks.requiredFields.mockResolvedValue({ data: { material_grade: false, model: false, color: false, specification: false, brand: false } })
  mocks.renderSpec.mockResolvedValue({ data: '300mm' })
  mocks.renderModel.mockResolvedValue({ data: 'PC-300' })
  mocks.checkModel.mockResolvedValue({ data: null })
  mocks.configuration.mockImplementation((id) =>
    Promise.resolve({ data: config(id, id === 2 ? 'PC' : 'PET') })
  )
  mocks.save.mockResolvedValue({
    data: { materialId: 100, materialCode: 'RM100', materialName: '测试物料' },
  })
})

describe('新增物料参考建档', () => {
  const referenceConfig = (): MaterialMasterConfiguration => {
    const base = config(3, 'PET')
    return { ...base, schema: { ...base.schema,
      fields: [{ key: 'surface', label: '表面', type: 'string', required: false }],
    } }
  }
  const reference = () => ({ data: {
    material: {
      materialId: 81, materialCode: 'RM081', materialName: '现有PET片材', categoryId: 3,
      materialMeta: 'PET', materialForm: 'SHEET', unit: 'M', widthMm: 200, lengthMm: 300,
      thicknessMm: 0.2, color: '透明', model: 'OLD-81',
    },
    attributes: { surface: '哑面' }, tags: [], configuration: referenceConfig(),
  } })

  it('通过公共物料选择器带入参考档案，保留本次名称和 BOM 简单尺寸，保存为新物料', async () => {
    mocks.detail.mockResolvedValue(reference())
    const wrapper = create({ fromBom: true, presetData: { materialName: '新PET片材', specification: '340*305mm', unit: 'M' } })
    try {
      await flushPromises()
      const state = (wrapper.vm as any).$.setupState
      const selector = wrapper.findComponent({ name: 'MaterialSelector' })
      expect(selector.exists()).toBe(true)
      expect(selector.props('allowCreate')).toBe(false)
      expect(selector.props('showMaterialCode')).toBe(true)
      selector.vm.$emit('select', {
        materialId: 81, materialCode: 'RM081', materialName: '现有PET片材', specification: '200*300mm',
      })
      await flushPromises()
      expect(mocks.detail).toHaveBeenCalledWith(81)
      expect(selector.props('materialId')).toBe(81)
      expect(selector.props('materialName')).toBe('现有PET片材')
      expect(state.form).toMatchObject({
        materialId: undefined, materialCode: undefined, materialName: '新PET片材',
        categoryId: 3, materialMeta: 'PET', color: ['透明'], unit: 'M',
        widthMm: 340, lengthMm: 305, thicknessMm: 0.2,
        attributeJson: { surface: '哑面' },
      })
      expect(state.form.model).toBe('')
      await wrapper.findAll('button').find((button) => button.text() === '保存物料')!.trigger('click')
      await flushPromises()
      expect(mocks.save).toHaveBeenCalledWith(expect.objectContaining({
        materialId: undefined, materialName: '新PET片材', widthMm: 340, lengthMm: 305,
        attributeJson: { surface: '哑面' },
      }))
    } finally {
      wrapper.unmount()
    }
  })

  it('复杂 BOM 规格不推断尺寸，参考物料尺寸保留供人工修改', async () => {
    mocks.detail.mockResolvedValue(reference())
    const wrapper = create({ fromBom: true, presetData: { materialName: '新片材', specification: 'PET 340*305mm' } })
    try {
      await flushPromises()
      const state = (wrapper.vm as any).$.setupState
      expect(state.form.widthMm).toBeNull()
      await state.selectReferenceMaterial(81)
      await flushPromises()
      expect(state.form).toMatchObject({ widthMm: 200, lengthMm: 300, thicknessMm: 0.2 })
    } finally {
      wrapper.unmount()
    }
  })

  it('普通新增未填写名称时沿用参考物料名称和尺寸', async () => {
    mocks.detail.mockResolvedValue(reference())
    const wrapper = create()
    try {
      await flushPromises()
      const state = (wrapper.vm as any).$.setupState
      await state.selectReferenceMaterial(81)
      await flushPromises()
      expect(state.form).toMatchObject({ materialId: undefined, materialName: '现有PET片材',
        widthMm: 200, lengthMm: 300, thicknessMm: 0.2, attributeJson: { surface: '哑面' } })
    } finally {
      wrapper.unmount()
    }
  })

  it('编辑物料不出现参考建档入口', async () => {
    mocks.detail.mockResolvedValue(reference())
    const wrapper = create({ materialId: 81 })
    await flushPromises()
    expect(wrapper.find('[data-test="reference-material"]').exists()).toBe(false)
    wrapper.unmount()
  })
})

describe('品类/子类两级选择（dev-20261104-008）', () => {
  const cat = (id: number, name: string, level: number, parentId: number | null, selectable: boolean) => ({
    categoryId: id,
    categoryCode: `C${id}`,
    categoryName: name,
    parentId,
    categoryLevel: level,
    materialType: 'R',
    pathName: `原材料/${name}`,
    selectable,
  })
  it('品类下拉含"有子类的父级"，选中父级才出现子类，且不调用模板接口', async () => {
    mocks.categories.mockResolvedValue({
      data: [
        cat(13, '原材料', 1, 0, false),
        cat(17, '辅材', 2, 13, false),
        cat(18, 'PC膜/片', 3, 17, true),
        cat(29, '电子元件/辅料', 3, 17, false),
        cat(32, 'LED', 4, 29, true),
        cat(33, '端子', 4, 29, true),
      ],
    })
    const wrapper = create()
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    // 父级（29，有子类）与普通叶子（18）都在品类下拉里
    expect(state.parentCategoryOptions.map((c: any) => c.categoryId)).toEqual([17, 18, 29])
    expect(state.subCategoryOptions).toEqual([])

    // 选父级 29：不加载模板，等选子类
    await state.selectParentCategory(29)
    expect(state.subCategoryOptions.map((c: any) => c.categoryName)).toEqual(['LED', '端子'])
    expect(mocks.configuration).not.toHaveBeenCalled()

    // 选子类 32：按子类加载模板
    await state.selectCategory(32)
    expect(mocks.configuration).toHaveBeenCalledWith(32)
  })
  it('一级可选叶子（半成品/成品）出现在品类下拉，一级父类不出现', async () => {
    mocks.categories.mockResolvedValue({
      data: [
        cat(13, '原材料', 1, 0, false),
        { ...cat(14, '半成品', 1, 0, true), categoryCode: 'SEMI', materialType: 'S', pathName: '半成品' },
        { ...cat(15, '成品', 1, 0, true), categoryCode: 'FINISHED', materialType: 'F', pathName: '成品' },
        cat(17, '辅材', 2, 13, false),
        cat(18, 'PC膜/片', 3, 17, true),
      ],
    })
    const wrapper = create()
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    expect(state.parentCategoryOptions.map((c: any) => c.categoryId)).toEqual([14, 15, 17, 18])
  })
})

describe('物料一次保存与异步品类切换', () => {
  it('新建只调用一次主数据保存，成功后返回完整物料', async () => {
    const wrapper = create()
    await flushPromises()
    wrapper.getComponent('[data-test="material-category"]').vm.$emit('change', 2)
    await flushPromises()
    // 名称输入独立于前面的供应商品名；以语义定位，避免字段插入导致错填。
    const nameInput = wrapper.get('[data-test="material-name"]')
    await nameInput.setValue('测试原名称')
    await wrapper
      .findAll('button')
      .find((b) => b.text() === '保存物料')!
      .trigger('click')
    await flushPromises()
    expect(mocks.save).toHaveBeenCalledTimes(1)
    expect(mocks.save.mock.calls[0][0]).toMatchObject({
      materialName: '测试原名称',
      categoryId: 2,
      materialMeta: 'PC',
      unit: 'M',
      attributeJson: {},
    })
    expect(wrapper.emitted('success')?.[0][0]).toMatchObject({ materialId: 100 })
    wrapper.unmount()
  })

  it('保存失败保留弹窗和草稿，不发成功事件', async () => {
    mocks.save.mockRejectedValue(Error('事务回滚'))
    const wrapper = create()
    await flushPromises()
    wrapper.getComponent('[data-test="material-category"]').vm.$emit('change', 2)
    await flushPromises()
    await wrapper.get('[data-test="material-name"]').setValue('失败后保留')
    await wrapper
      .findAll('button')
      .find((b) => b.text() === '保存物料')!
      .trigger('click')
    await flushPromises()
    expect(wrapper.emitted('success')).toBeUndefined()
    expect(wrapper.emitted('update:modelValue')).toBeUndefined()
    expect(mocks.error).toHaveBeenCalledWith('事务回滚')
    expect(wrapper.get('[data-test="material-name"]').element.value).toBe('失败后保留')
    wrapper.unmount()
  })

  it('改库存单位遇 BOM 引用确认后带 syncReferences 重试并提示复核数量', async () => {
    const message = '该物料被 BOM 引用（BOM #6 第 6 行（单位 ㎡）），修改库存单位需确认同步更新 BOM 行单位（数量不换算，请复核）；确认后重试保存'
    mocks.save.mockRejectedValueOnce(Error(message)).mockResolvedValueOnce({
      data: { materialId: 100, materialCode: 'RM100', materialName: '测试物料' },
    })
    mocks.confirm.mockResolvedValue(undefined)
    const wrapper = create()
    await flushPromises()
    wrapper.getComponent('[data-test="material-category"]').vm.$emit('change', 2)
    await flushPromises()
    await wrapper.get('[data-test="material-name"]').setValue('改单位物料')
    await wrapper.findAll('button').find((b) => b.text() === '保存物料')!.trigger('click')
    await flushPromises()
    expect(mocks.confirm).toHaveBeenCalledOnce()
    expect(mocks.save).toHaveBeenCalledTimes(2)
    expect(mocks.save.mock.calls[1][0]).toMatchObject({ syncReferences: true })
    expect(mocks.success).toHaveBeenCalledWith('物料保存成功；BOM 行单位已同步，数量请复核')
    expect(wrapper.emitted('success')?.[0][0]).toMatchObject({ materialId: 100 })
    wrapper.unmount()
  })

  it('旧品类响应晚到也不会覆盖新选择', async () => {
    let resolveOld!: (value: unknown) => void
    mocks.configuration.mockImplementation((id) =>
      id === 2
        ? new Promise((resolve) => {
            resolveOld = resolve
          })
        : Promise.resolve({ data: config(3, 'PET') })
    )
    const wrapper = create()
    await flushPromises()
    wrapper.getComponent('[data-test="material-category"]').vm.$emit('change', 2)
    wrapper.getComponent('[data-test="material-category"]').vm.$emit('change', 3)
    await flushPromises()
    resolveOld({ data: config(2, 'PC') })
    await flushPromises()
    expect(wrapper.findComponent({ name: 'MaterialAttributeFields' }).props('schema')).toEqual(
      config(3, 'PET').schema
    )
    expect(wrapper.findComponent('[data-test="material-category"]').props('modelValue')).toBe(3)
    wrapper.unmount()
  })
})


describe('公共字段必填读取品类配置', () => {
  const rules = (fields = {}) => ({ data: { material_grade: false, model: false, color: false, specification: false, brand: false, ...fields } })
  const stateOf = (wrapper: ReturnType<typeof create>) => (wrapper.vm as any).$.setupState

  it('旧配置仍勾选材料显示名时不展示或拦截，名称和供应商品名独立保存', async () => {
    mocks.requiredFields.mockResolvedValue(rules({ material_grade: true }))
    mocks.configuration.mockImplementation((id) => Promise.resolve({ data: {
      ...config(id, '其他基材'), schema: { ...config(id, '其他基材').schema,
        meta_options: ['PU', 'PP'], default_meta: null, default_form: null, meta_required: false },
    } }))
    const wrapper = create()
    await flushPromises()
    const state = stateOf(wrapper)
    await state.selectCategory(2)
    state.form.materialMeta = ''; state.form.materialForm = ''
    state.form.nameManual = true; state.form.materialName = '其他基材名称'
    state.form.supplierMaterialName = '供应商料号ABC'
    expect(wrapper.find('[label="材料显示名"]').exists()).toBe(false)
    expect(state.commonFieldRequired('material_grade')).toBe(false)
    await state.save()
    expect(mocks.save).toHaveBeenCalledWith(expect.objectContaining({
      materialName: '其他基材名称', supplierMaterialName: '供应商料号ABC', materialMeta: '', materialForm: '',
    }))
    expect(mocks.warning).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('取消颜色必填后允许空颜色新建；下次打开读取最新配置', async () => {
    mocks.requiredFields.mockResolvedValue(rules({ color: true }))
    const wrapper = create()
    await flushPromises()
    const state = stateOf(wrapper)
    await state.selectCategory(2)
    expect(state.commonFieldRequired('color')).toBe(true)
    await state.save()
    expect(mocks.warning).toHaveBeenCalledWith('颜色不能为空（PC 必填）')
    expect(mocks.save).not.toHaveBeenCalled()
    mocks.requiredFields.mockResolvedValue(rules())
    await wrapper.setProps({ modelValue: false })
    await wrapper.setProps({ modelValue: true })
    await flushPromises()
    await state.selectCategory(2)
    expect(state.commonFieldRequired('color')).toBe(false)
    await state.save()
    expect(mocks.save).toHaveBeenCalledWith(expect.objectContaining({ color: '', categoryId: 2 }))
    expect(mocks.requiredFields).toHaveBeenCalledTimes(2)
    wrapper.unmount()
  })

  it('品类开启颜色多选时允许选多个，保存提交 JSON 文本列表', async () => {
    const pc = { ...config(2, 'PC').category, colorMulti: true }
    mocks.categories.mockResolvedValue({ data: [pc, config(3, 'PET').category] })
    mocks.dictionaries.mockResolvedValue({
      data: {
        material_meta: [{ code: 'PC', label: 'PC' }],
        unit: [{ code: 'M', label: '米' }],
        color: [
          { code: 'RED', label: '红' },
          { code: 'YELLOW_GREEN', label: '黄绿' },
        ],
      },
    })
    const wrapper = create()
    await flushPromises()
    const state = stateOf(wrapper)
    await state.selectCategory(2)
    await flushPromises()
    expect(state.colorMultiEnabled).toBe(true)
    state.form.color = ['黄绿', '红']
    await state.save()
    expect(mocks.save).toHaveBeenCalledWith(expect.objectContaining({ color: '["红","黄绿"]' }))
    wrapper.unmount()
  })

  it('勾选品牌后显示必填星号，空品牌保存被前端拦截且文案与后端一致', async () => {
    mocks.requiredFields.mockResolvedValue(rules({ brand: true }))
    const wrapper = create()
    await flushPromises()
    const state = stateOf(wrapper)
    await state.selectCategory(2)
    expect(wrapper.findAll('[label="品牌"]').some(item => item.attributes('required') !== undefined)).toBe(true)
    await state.save()
    expect(mocks.warning).toHaveBeenCalledWith('品牌不能为空（PC 必填）')
    expect(mocks.save).not.toHaveBeenCalled()
    state.form.brand = '3M'
    await state.save()
    expect(mocks.save).toHaveBeenCalledOnce()
    wrapper.unmount()
  })

  it('规格必填用保存前的服务端规格渲染结果，不采信旧预览', async () => {
    mocks.requiredFields.mockResolvedValue(rules({ specification: true }))
    mocks.renderSpec.mockResolvedValueOnce({ data: null })
    const wrapper = create()
    await flushPromises()
    const state = stateOf(wrapper)
    await state.selectCategory(2)
    await state.save()
    expect(mocks.warning).toHaveBeenCalledWith('规格不能为空（PC 必填）')
    expect(mocks.save).not.toHaveBeenCalled()
    await state.save()
    expect(mocks.save).toHaveBeenCalledOnce()
    wrapper.unmount()
  })

  it('必填读取失败阻止保存，旧响应不会覆盖新选择或父级选择', async () => {
    mocks.requiredFields.mockRejectedValueOnce(Error('必填读取失败'))
    const wrapper = create()
    await flushPromises()
    const state = stateOf(wrapper)
    await state.selectCategory(2)
    expect(state.configuration).toBeUndefined()
    await state.save()
    expect(mocks.save).not.toHaveBeenCalled()
    let resolveOld!: (value: unknown) => void
    mocks.requiredFields.mockImplementation(id => id === 2 ? new Promise(resolve => { resolveOld = resolve }) : Promise.resolve(rules({ brand: true })))
    const old = state.selectCategory(2)
    await state.selectCategory(3)
    resolveOld(rules({ color: true }))
    await old
    expect(state.commonFieldRequired('brand')).toBe(true)
    expect(state.commonFieldRequired('color')).toBe(false)
    const pending = state.selectCategory(2)
    state.categories.push({ ...config(4, '子类').category, parentId: 3 })
    await state.selectParentCategory(3)
    resolveOld(rules({ color: true }))
    await pending
    expect(state.configuration).toBeUndefined()
    expect(state.form.categoryId).toBeNull()
    wrapper.unmount()
  })

  it('编辑已有物料即使切换品类也不追溯公共字段必填', async () => {
    mocks.detail.mockResolvedValue({ data: {
      material: { materialId: 100, categoryId: 2, materialName: '已有物料', unit: 'M' },
      attributes: {}, tags: [], configuration: config(2, 'PC'),
    } })
    const wrapper = create({ materialId: 100 })
    await flushPromises()
    const state = stateOf(wrapper)
    await state.selectCategory(3)
    await state.save()
    expect(mocks.requiredFields).not.toHaveBeenCalled()
    expect(state.commonFieldRequired('brand')).toBe(false)
    expect(mocks.save).toHaveBeenCalledOnce()
    wrapper.unmount()
  })

  it('BOM 快速建档仍豁免颜色，其余勾选照常校验', async () => {
    mocks.requiredFields.mockResolvedValue(rules({ color: true, brand: true }))
    const wrapper = create({ fromBom: true })
    await flushPromises()
    const state = stateOf(wrapper)
    await state.selectCategory(2)
    expect(state.commonFieldRequired('color')).toBe(false)
    await state.save()
    expect(mocks.warning).toHaveBeenCalledWith('品牌不能为空（PC 必填）')
    wrapper.unmount()
  })
})


describe('名称型号规格集中结果区', () => {
  it('三项各保留一处，移出录入依据；规格只读，右侧仍属于同一表单', async () => {
    const wrapper = create()
    await flushPromises()
    for (const field of ['material-name', 'material-model', 'material-spec-field']) {
      expect(wrapper.findAll(`[data-test="${field}"]`)).toHaveLength(1)
      expect(wrapper.get('.master-preview').find(`[data-test="${field}"]`).exists()).toBe(true)
      expect(wrapper.get('.master-fields').find(`[data-test="${field}"]`).exists()).toBe(false)
    }
    expect(wrapper.get('.master-form').find('.master-preview').exists()).toBe(true)
    expect(wrapper.get('[data-test="material-spec-field"]').find('input').exists()).toBe(false)
    expect(wrapper.text()).not.toContain('材料 + 型号 + 颜色（品牌）')
    wrapper.unmount()
  })

  it('右侧名称手改后保留，按规则生成按钮重新使用当前规则结果', async () => {
    const wrapper = create()
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    await state.selectCategory(2)
    await wrapper.get('[data-test="material-name"]').setValue('习惯名称')
    expect(state.form.nameManual).toBe(true)
    state.ruleName = '规则生成名称'
    await flushPromises()
    expect(state.form.materialName).toBe('习惯名称')
    await wrapper.get('[data-test="material-name-generate"]').trigger('click')
    expect(state.form.nameManual).toBe(false)
    expect(state.form.materialName).toBe('规则生成名称')
    wrapper.unmount()
  })
})

describe('物料名称撤销修改（dev-20261110-001）', () => {
  const stateOf = (wrapper: ReturnType<typeof create>) => (wrapper.vm as any).$.setupState

  it('新增撤销手动改名后恢复按当前资料自动命名，按钮统一叫撤销修改', async () => {
    const wrapper = create()
    await flushPromises()
    const state = stateOf(wrapper)
    state.form.materialMeta = 'PC'
    await flushPromises()
    expect(wrapper.find('[data-test="material-name-revert"]').exists()).toBe(false)
    await wrapper.get('[data-test="material-name"]').setValue('手改名称')
    await wrapper.get('[data-test="material-name"]').setValue('再次手改')
    state.form.brand = '新品牌'
    await flushPromises()
    const revert = wrapper.get('[data-test="material-name-revert"]')
    expect(revert.text()).toBe('撤销修改')
    await revert.trigger('click')
    expect(state.form.materialName).toBe(state.autoName)
    expect(state.form.nameManual).toBe(false)
    expect(wrapper.find('[data-test="material-name-revert"]').exists()).toBe(false)
    wrapper.unmount()
  })

  it('编辑撤销回到打开时名称，按规则生成后也能撤销，不保存或改动其他字段', async () => {
    mocks.detail.mockResolvedValue({ data: {
      material: { materialId: 100, categoryId: 2, materialName: '历史名称', model: 'OLD', unit: 'M' },
      attributes: {}, tags: [], configuration: config(2, 'PC'),
    } })
    const wrapper = create({ materialId: 100 })
    await flushPromises()
    const state = stateOf(wrapper)
    await wrapper.get('[data-test="material-name"]').setValue('手动改名')
    state.form.brand = '新品牌'
    await flushPromises()
    await wrapper.get('[data-test="material-name-revert"]').trigger('click')
    await flushPromises()
    expect(state.form.materialName).toBe('历史名称')
    expect(state.form.brand).toBe('新品牌')
    const generate = wrapper.get('[data-test="material-name-generate"]')
    expect(generate.text()).toBe('按规则生成')
    await generate.trigger('click')
    await flushPromises()
    expect(state.form.materialName).toBe(state.autoName)
    await wrapper.get('[data-test="material-name-revert"]').trigger('click')
    await flushPromises()
    expect(state.form.materialName).toBe('历史名称')
    expect(mocks.save).not.toHaveBeenCalled()
    expect(wrapper.find('[data-test="material-name-revert"]').exists()).toBe(false)
    wrapper.unmount()
  })

  it('新增预填名称按规则生成后，可撤销回到预填值；重新打开不沿用回退点', async () => {
    const wrapper = create()
    await flushPromises()
    const state = stateOf(wrapper)
    await state.selectCategory(2)
    state.form.materialName = 'BOM预填名称'
    state.form.nameManual = true
    await flushPromises()
    await wrapper.get('[data-test="material-name-generate"]').trigger('click')
    await flushPromises()
    await wrapper.get('[data-test="material-name-revert"]').trigger('click')
    await flushPromises()
    expect(state.form.materialName).toBe('BOM预填名称')
    expect(state.form.nameManual).toBe(true)
    await wrapper.get('[data-test="material-name"]').setValue('本次修改')
    await wrapper.setProps({ modelValue: false })
    await wrapper.setProps({ modelValue: true })
    await flushPromises()
    expect(state.nameUndo).toBe(null)
    expect(wrapper.find('[data-test="material-name-revert"]').exists()).toBe(false)
    wrapper.unmount()
  })
})

describe('型号还原命名（dev-20261107-018）', () => {
  const stateOf = (wrapper: ReturnType<typeof create>) => (wrapper.vm as any).$.setupState
  const withPattern = (id = 2): MaterialMasterConfiguration => {
    const base = config(id, 'PC')
    return {
      ...base,
      schema: {
        ...base.schema,
        model_pattern: { fields: ['materialMeta', 'color'], separator: '-', empty: 'skip' },
      },
    }
  }

  it('新建态手改型号后出现「恢复按规则生成」，点击回到自动同步并立即重算', async () => {
    mocks.configuration.mockResolvedValue({ data: withPattern() })
    mocks.renderModel.mockResolvedValue({ data: 'PC-BLACK-001' })
    const wrapper = create()
    await flushPromises()
    const state = stateOf(wrapper)
    await state.selectCategory(2)
    await flushPromises()
    expect(wrapper.find('[data-test="material-model-restore-auto"]').exists()).toBe(false)

    await wrapper.get('[data-test="material-model"]').setValue('手改型号')
    expect(state.modelManual).toBe(true)
    const restore = wrapper.get('[data-test="material-model-restore-auto"]')
    expect(restore.text()).toBe('恢复按规则生成')

    await restore.trigger('click')
    await flushPromises()
    expect(state.modelManual).toBe(false)
    expect(state.form.model).toBe('PC-BLACK-001')
    expect(mocks.renderModel).toHaveBeenCalled()
    wrapper.unmount()
  })

  it('新建态「撤销手改」回退到最近规则值，且不请求规则接口', async () => {
    const wrapper = create()
    await flushPromises()
    const state = stateOf(wrapper)
    await state.selectCategory(2)
    await flushPromises()
    state.modelAutoValue = 'PC-BLACK-002'
    await wrapper.get('[data-test="material-model"]').setValue('手改型号')
    const calls = mocks.renderModel.mock.calls.length
    const revert = wrapper.get('[data-test="material-model-revert"]')
    expect(revert.text()).toBe('撤销手改')
    await revert.trigger('click')
    await flushPromises()
    expect(state.form.model).toBe('PC-BLACK-002')
    expect(state.modelManual).toBe(false)
    expect(mocks.renderModel.mock.calls.length).toBe(calls)
    wrapper.unmount()
  })

  it('编辑态保留「按规则重算」，「撤销修改」回到打开时型号且不发请求', async () => {
    mocks.detail.mockResolvedValue({
      data: {
        material: {
          materialId: 100,
          categoryId: 2,
          materialName: '已有物料',
          model: 'OLD-001',
          unit: 'M',
        },
        attributes: {},
        tags: [],
        configuration: withPattern(),
      },
    })
    const wrapper = create({ materialId: 100 })
    await flushPromises()
    const state = stateOf(wrapper)
    expect(state.modelBaseline).toBe('OLD-001')
    expect(wrapper.get('[data-test="material-model-regenerate"]').text()).toBe('按规则重算')

    await wrapper.get('[data-test="material-model"]').setValue('手改型号')
    const calls = mocks.renderModel.mock.calls.length
    const revert = wrapper.get('[data-test="material-model-revert"]')
    expect(revert.text()).toBe('撤销修改')
    await revert.trigger('click')
    await flushPromises()
    expect(state.form.model).toBe('OLD-001')
    expect(mocks.renderModel.mock.calls.length).toBe(calls)
    wrapper.unmount()
  })
})

describe('复制回显与常驻规则按钮（dev-20261110-009）', () => {
  const stateOf = (wrapper: ReturnType<typeof create>) => (wrapper.vm as any).$.setupState
  const patterned = (): MaterialMasterConfiguration => {
    const base = config(4, '子类')
    return { ...base, schema: { ...base.schema,
      name_pattern: { fields: ['model'], separator: '-', empty: 'skip' },
      model_pattern: { fields: ['meta'], separator: '-', empty: 'skip' },
    } }
  }
  const detail = (configuration = patterned(), materialName = '历史名称') => ({ data: {
    material: { materialId: 100, categoryId: 4, materialName, materialMeta: 'PC', model: 'OLD', unit: 'M' },
    attributes: { surface: 'matte' }, tags: [], configuration,
  } })

  it('复制打开即回显父子品类，保留模板属性并自动生成名称与型号', async () => {
    vi.useFakeTimers()
    mocks.categories.mockResolvedValue({ data: [
      { ...config(2, '父类').category, selectable: false },
      { ...config(4, '子类').category, parentId: 2, categoryLevel: 4 },
    ] })
    mocks.detail.mockResolvedValue(detail())
    const wrapper = create({ copyFromId: 100 })
    try {
      await flushPromises()
      const state = stateOf(wrapper)
      expect(state.parentCategoryId).toBe(2)
      expect(wrapper.findComponent('[data-test="material-category"]').props('modelValue')).toBe(2)
      expect(wrapper.findComponent('[data-test="material-subcategory"]').props('modelValue')).toBe(4)
      expect(state.configuration.schema.model_pattern.fields).toEqual(['meta'])
      expect(state.form.attributeJson).toEqual({ surface: 'matte' })
      expect(mocks.requiredFields).toHaveBeenCalledWith(4)
      await vi.advanceTimersByTimeAsync(650)
      expect(state.form.model).toBe('PC-300')
      expect(state.form.materialName).toBe('当前规则名称')
      expect(state.form.nameManual).toBe(false)
      expect(wrapper.get('[data-test="material-model-regenerate"]').text()).toBe('重新生成')
      expect(wrapper.findComponent({ name: 'MaterialAttributeFields' }).exists()).toBe(true)
    } finally {
      wrapper.unmount()
      vi.useRealTimers()
    }
  })

  it('无父级记录的复制物料回显自身品类', async () => {
    mocks.detail.mockResolvedValue(detail(config(4, '叶子')))
    mocks.categories.mockResolvedValue({ data: [{ ...config(4, '叶子').category, parentId: null }] })
    const wrapper = create({ copyFromId: 100 })
    await flushPromises()
    expect(stateOf(wrapper).parentCategoryId).toBe(4)
    wrapper.unmount()
  })

  it('自动态按钮可见，点击请求当前资料，重算后继续自动同步', async () => {
    mocks.configuration.mockResolvedValue({ data: patterned() })
    const wrapper = create()
    await flushPromises()
    const state = stateOf(wrapper)
    await state.selectCategory(4)
    state.form.brand = '当前品牌'
    await flushPromises()
    await wrapper.get('[data-test="material-model-regenerate"]').trigger('click')
    await flushPromises()
    expect(state.form.model).toBe('PC-300')
    expect(state.modelManual).toBe(false)
    await wrapper.get('[data-test="material-name-generate"]').trigger('click')
    await flushPromises()
    expect(mocks.renderNaming).toHaveBeenCalledWith(4, expect.objectContaining({ brand: '当前品牌', model: 'PC-300' }))
    expect(state.form.materialName).toBe('当前规则名称')
    expect(state.form.nameManual).toBe(false)
    expect(mocks.confirm).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('未配规则时明确提示；型号按钮不请求生成且保留手填值', async () => {
    const wrapper = create()
    await flushPromises()
    const state = stateOf(wrapper)
    await state.selectCategory(2)
    await wrapper.get('[data-test="material-model"]').setValue('手填型号')
    await wrapper.get('[data-test="material-model-regenerate"]').trigger('click')
    expect(wrapper.text()).toContain('该品类未配置型号规则，请手工填写型号')
    expect(wrapper.text()).toContain('该品类未配置命名规则')
    expect(mocks.info).toHaveBeenCalledWith('该品类未配置型号规则，请手工填写型号')
    expect(mocks.renderModel).not.toHaveBeenCalled()
    expect(state.form.model).toBe('手填型号')
    expect(state.modelManual).toBe(true)
    await wrapper.get('[data-test="material-name-generate"]').trigger('click')
    expect(mocks.info).toHaveBeenCalledWith(expect.stringContaining('该品类未配置命名规则'))
    expect(mocks.error).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('编辑名称即使等于旧默认结果也不自动重算；型号重算须确认且可取消', async () => {
    vi.useFakeTimers()
    mocks.detail.mockResolvedValue(detail(patterned(), 'PCOLD'))
    const wrapper = create({ materialId: 100 })
    try {
      await flushPromises()
      await vi.advanceTimersByTimeAsync(650)
      const state = stateOf(wrapper)
      expect(state.form.materialName).toBe('PCOLD')
      expect(state.form.model).toBe('OLD')
      expect(mocks.renderModel).not.toHaveBeenCalled()
      mocks.confirm.mockRejectedValueOnce('cancel')
      await wrapper.get('[data-test="material-model-regenerate"]').trigger('click')
      await flushPromises()
      expect(mocks.confirm).toHaveBeenCalledOnce()
      expect(state.form.model).toBe('OLD')
      expect(mocks.renderModel).not.toHaveBeenCalled()
      await wrapper.get('[data-test="material-model-regenerate"]').trigger('click')
      await flushPromises()
      expect(mocks.confirm).toHaveBeenCalledTimes(2)
      expect(state.form.model).toBe('PC-300')
      expect(state.form.materialName).toBe('PCOLD')
      expect(mocks.save).not.toHaveBeenCalled()
    } finally {
      wrapper.unmount()
      vi.useRealTimers()
    }
  })

  it.each([{ readonly: true }, { materialId: 100 }, {}])('只读或无相应权限时不显示规则按钮 %j', async (props) => {
    mocks.detail.mockResolvedValue(detail())
    mocks.hasPermission.mockReturnValue(!!('readonly' in props))
    const wrapper = create(props)
    await flushPromises()
    expect(wrapper.find('[data-test="material-name-generate"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="material-model-regenerate"]').exists()).toBe(false)
    wrapper.unmount()
  })
})

describe('按品类带默认仓库', () => {
  function categories() {
    mocks.categories.mockResolvedValue({ data: [
      { ...config(2, 'PET').category, categoryCode: 'RAW_BASE_PET' },
      { ...config(31, '油墨').category, categoryCode: 'RAW_INK' },
      { ...config(14, '半成品').category, categoryCode: 'SEMI', materialType: 'S' },
      { ...config(15, '成品').category, categoryCode: 'FINISHED', materialType: 'F' },
    ] })
  }
  it('新增四类正确带出，切品类更新自动值并保存真实仓库ID', async () => {
    categories()
    const wrapper = create()
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    for (const [categoryId, warehouseId] of [[2,102],[31,103],[14,104],[15,101]]) {
      await state.selectCategory(categoryId)
      await flushPromises()
      expect(state.form.defaultWarehouseId).toBe(warehouseId)
    }
    state.form.materialName = '人工名称'; state.form.nameManual = true
    await state.save()
    expect(mocks.save.mock.calls[0][0].defaultWarehouseId).toBe(101)
    wrapper.unmount()
  })
  it('手动选择优先，后续切换品类不覆盖', async () => {
    categories()
    const wrapper = create()
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    await state.selectCategory(2)
    const selector = wrapper.findComponent(WarehouseSelector)
    selector.vm.$emit('update:modelValue', 104)
    selector.vm.$emit('change', { warehouseId: 104 })
    await state.selectCategory(31)
    await flushPromises()
    expect(state.form.defaultWarehouseId).toBe(104)
    wrapper.unmount()
  })
  it('仓库列表迟到不覆盖已手选的仓库', async () => {
    let resolve!: (value: any) => void
    mocks.warehouses.mockImplementation(() => new Promise(r => { resolve = r }))
    const wrapper = create()
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    await state.selectCategory(2)
    const selector = wrapper.findComponent(WarehouseSelector)
    selector.vm.$emit('update:modelValue', 104)
    selector.vm.$emit('change', { warehouseId: 104 })
    resolve({ data: [{ warehouseId: 102, warehouseCode: 'WH-RAW', status: '1' }] })
    await flushPromises()
    expect(state.form.defaultWarehouseId).toBe(104)
    wrapper.unmount()
  })
  it.each([null, 103])('编辑已有档案的仓库%s保持原值', async defaultWarehouseId => {
    mocks.detail.mockResolvedValue({ data: { material: { materialId: 100, categoryId: 2, unit: 'M', defaultWarehouseId }, attributes: {}, tags: [], configuration: config(2, 'PET') } })
    const wrapper = create({ materialId: 100 })
    await flushPromises()
    expect((wrapper.vm as any).$.setupState.form.defaultWarehouseId).toBe(defaultWarehouseId)
    wrapper.unmount()
  })
  it('参考物料优先带入源仓库，未设仓库时才按品类带出', async () => {
    const detail = { material: { materialId: 81, categoryId: 2, unit: 'M', defaultWarehouseId: 104 }, attributes: {}, tags: [], configuration: config(2, 'PET') }
    mocks.detail.mockResolvedValue({ data: detail })
    const wrapper = create()
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    await state.selectReferenceMaterial(81)
    await flushPromises()
    expect(state.form.defaultWarehouseId).toBe(104)
    wrapper.unmount()
    mocks.detail.mockResolvedValue({ data: { ...detail, material: { ...detail.material, defaultWarehouseId: null } } })
    const blank = create()
    await flushPromises()
    await (blank.vm as any).$.setupState.selectCategory(2)
    await flushPromises()
    expect((blank.vm as any).$.setupState.form.defaultWarehouseId).toBe(102)
    await (blank.vm as any).$.setupState.selectReferenceMaterial(81)
    await flushPromises()
    expect((blank.vm as any).$.setupState.form.defaultWarehouseId).toBe(102)
    blank.unmount()
  })
})

describe('双单位试算和保存', () => {
  it('卷材试算把档案长度mm转换为接口要求的每卷长度m', async () => {
    mocks.measurementPreview.mockResolvedValue({ data: {} })
    const wrapper = create()
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    state.form.measurementPolicy = { physicalUnit: 'ROLL', priceUnit: '㎡', mode: 'ROLL_AREA' }
    state.form.widthMm = 300
    state.form.lengthMm = 30000
    await state.previewMeasurement()
    expect(mocks.measurementPreview.mock.calls[0][0]).toMatchObject({ actual: { widthMm: 300, rollLengthM: 30 } })
    wrapper.unmount()
  })
  it('默认仓库位于顶部参考已有物料同行右侧，沿用公共选择器', async () => {
    const wrapper = create()
    await flushPromises()
    const top = wrapper.find('[data-test="material-top-row"]')
    expect(top.find('[data-test="reference-material"]').exists()).toBe(true)
    expect(top.find('[data-test="default-warehouse-field"]').exists()).toBe(true)
    expect(top.html().indexOf('reference-material')).toBeLessThan(top.html().indexOf('default-warehouse-field'))
    expect(wrapper.findAll('[data-test="default-warehouse-field"]')).toHaveLength(1)
    wrapper.unmount()
  })
  it('新增直接启用品类模板的面积默认策略，编辑无策略旧档案保持未配置', async () => {
    const template = config(2, '胶带/胶膜')
    template.schema.measurement_defaults = { physicalUnit: 'M', priceUnit: '㎡', mode: 'LENGTH_AREA' }
    mocks.configuration.mockResolvedValue({ data: template })
    const wrapper = create()
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    await state.selectCategory(2)
    expect(state.form.measurementPolicy).toEqual(template.schema.measurement_defaults)
    wrapper.unmount()
    mocks.detail.mockResolvedValue({ data: { material: { materialId: 100, categoryId: 2, unit: 'M' }, attributes: {}, tags: [], configuration: template } })
    const editing = create({ materialId: 100 })
    await flushPromises()
    expect((editing.vm as any).$.setupState.form.measurementPolicy).toBeNull()
    editing.unmount()
  })
  it('保存明确配置并保留旧账本单位，重新打开按档案回显', async () => {
    const savedPolicy = { physicalUnit: 'ROLL', priceUnit: '㎡', mode: 'ROLL_AREA' }
    mocks.detail.mockResolvedValue({ data: { material: { materialId: 100, categoryId: 2, unit: '㎡', materialName: '卷材', measurementPolicyJson: JSON.stringify(savedPolicy) }, attributes: {}, tags: [], configuration: config(2, 'PC') } })
    const wrapper = create({ materialId: 100 })
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    expect(state.form.measurementPolicy).toEqual(savedPolicy)
    await state.save()
    expect(mocks.save.mock.calls[0][0]).toMatchObject({ unit: '㎡', measurementPolicy: savedPolicy })
    wrapper.unmount()
  })
  it('物料保存支持库存G、采购与计价KG的固定重量策略', async () => {
    const savedPolicy = { physicalUnit: 'G', priceUnit: 'KG', mode: 'GRAM_KILOGRAM' }
    mocks.dictionaries.mockResolvedValue({ data: { material_meta: [{ code: 'PC', label: 'PC' }], unit: [{ code: 'G', label: '克' }, { code: 'KG', label: '千克' }] } })
    mocks.detail.mockResolvedValue({ data: { material: { materialId: 100, categoryId: 2, unit: 'G', materialName: '油墨', measurementPolicyJson: JSON.stringify(savedPolicy) }, attributes: {}, tags: [], configuration: config(2, 'PC') } })
    const wrapper = create({ materialId: 100 })
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    expect(state.form.measurementPolicy).toEqual(savedPolicy)
    await state.save()
    expect(mocks.save.mock.calls[0][0]).toMatchObject({ unit: 'G', measurementPolicy: savedPolicy })
    wrapper.unmount()
  })
  it('MaterialFormDialog 透传 presetData.materialMeta 到主数据建档弹窗', () => {
    const presetData = { materialName: '红墨', materialMeta: 'INK' }
    const wrapper = shallowMount(MaterialFormDialog, {
      props: { modelValue: true, presetData },
    })
    expect(wrapper.findComponent(MaterialMasterFormDialog).props('presetData')).toEqual(presetData)
    wrapper.unmount()
  })

  it('采购新建物料预设主要供应商：表单带出供应商并随保存提交', async () => {
    const wrapper = create({
      presetData: {
        materialName: '3M98980',
        supplierId: 42,
        supplierName: '深圳市立凡硅胶制品有限公司',
      },
    })
    try {
      await flushPromises()
      const state = (wrapper.vm as any).$.setupState
      expect(state.form).toMatchObject({
        materialName: '3M98980',
        supplierId: 42,
        supplierName: '深圳市立凡硅胶制品有限公司',
      })
      await state.selectCategory(2)
      state.form.nameManual = true
      await state.save()
      expect(mocks.save).toHaveBeenCalledWith(expect.objectContaining({
        materialId: undefined,
        materialName: '3M98980',
        supplierId: 42,
        supplierName: '深圳市立凡硅胶制品有限公司',
      }))
    } finally {
      wrapper.unmount()
    }
  })
  it('入口预设材质 INK：新建即带出，切换品类不覆盖并锁定，保存仍提交 INK', async () => {
    const base = config(2, 'PC')
    mocks.configuration.mockResolvedValue({
      data: { ...base, schema: { ...base.schema, meta_options: ['INK', 'PC'], default_meta: 'PC' } },
    })
    const wrapper = create({ presetData: { materialName: '红墨', materialMeta: 'INK' } })
    try {
      await flushPromises()
      const state = (wrapper.vm as any).$.setupState
      expect(state.form.materialMeta).toBe('INK')
      expect(wrapper.find('[data-test="material-meta"]').attributes('disabled')).toBeDefined()
      await state.selectCategory(2)
      await flushPromises()
      expect(state.form.materialMeta).toBe('INK')
      await state.save()
      expect(mocks.save).toHaveBeenCalledWith(expect.objectContaining({ materialMeta: 'INK' }))
    } finally {
      wrapper.unmount()
    }
  })
  it('切换尺寸使旧试算失效，迟到响应不能覆盖当前草稿', async () => {
    let resolve: (response: unknown) => void = () => {}
    mocks.measurementPreview.mockImplementation(() => new Promise(r => { resolve = r }))
    const wrapper = create()
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    state.form.measurementPolicy = { physicalUnit: 'PCS', priceUnit: '㎡', mode: 'PIECE_AREA' }
    state.form.widthMm = 285
    state.form.lengthMm = 315
    await flushPromises()
    const pending = state.previewMeasurement()
    state.form.widthMm = 300
    await flushPromises()
    resolve({ data: { physicalQuantity: 1, priceQuantity: 0.089775, formula: '旧结果' } })
    await pending
    expect(state.measurementPreview).toBeUndefined()
    expect(mocks.measurementPreview.mock.calls[0][0]).toMatchObject({ actual: { widthMm: 285, lengthMm: 315 } })
    wrapper.unmount()
  })
})


describe('调配原料快速建档', () => {
  function inkConfig(): MaterialMasterConfiguration {
    const value = config(31, '油墨')
    value.category.categoryCode = 'RAW_INK'
    value.category.parentId = 0
    value.category.categoryLevel = 1
    value.category.materialType = 'I'
    value.category.pathName = '油墨'
    value.path = [value.category]
    value.schema = { ...value.schema, default_meta: 'INK', meta_options: ['INK'], default_form: null,
      default_unit: 'KG', measurement_defaults: { physicalUnit: 'KG', priceUnit: 'KG', mode: 'SAME' },
      model_pattern: { fields: ['grammage'], separator: '', empty: 'skip' },
      fields: [{ key: 'ink_type', label: '油墨类型', type: 'string', required: false }] }
    return value
  }
  function prepareInk() {
    mocks.categories.mockResolvedValue({ data: [inkConfig().category] })
    mocks.configuration.mockResolvedValue({ data: inkConfig() })
    mocks.dictionaries.mockResolvedValue({ data: { material_meta: [{ code: 'INK', label: '油墨' }],
      color: [{ code: 'BLACK', label: '黑色' }], unit: [{ code: 'G', label: '克' }, { code: 'KG', label: '千克' }] } })
  }
  it('自动定位油墨分类，默认G并隐藏尺寸克重等字段，保存走INK范围并带快速建档标记', async () => {
    prepareInk()
    const wrapper = create({ scope: 'INK', quickInk: true, presetData: { materialName: '黑色基料', materialMeta: 'INK' } })
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    expect(state.form.categoryId).toBe(31)
    expect(state.form.materialMeta).toBe('INK')
    expect(state.form.unit).toBe('G')
    expect(state.form.measurementPolicy).toEqual({ physicalUnit: 'G', priceUnit: 'G', mode: 'SAME' })
    expect(state.form.defaultWarehouseId).toBe(103)
    expect(wrapper.get('[data-test="ink-category-summary"]').text()).toContain('油墨')
    expect(wrapper.text()).not.toContain('克重(g/m²)')
    expect(wrapper.text()).not.toContain('厚度公差')
    expect(wrapper.text()).not.toContain('换算试算')
    expect(wrapper.findComponent({ name: 'MaterialSizeEditor' }).exists()).toBe(false)
    expect(wrapper.find('[data-test="material-model-field"]').exists()).toBe(false)
    state.form.color = ['黑色']
    await state.save()
    expect(mocks.renderModel).not.toHaveBeenCalled()
    expect(mocks.save).toHaveBeenCalledWith(expect.objectContaining({ inkQuickCreate: true, materialMeta: 'INK', unit: 'G', materialName: '黑色基料' }), 'INK')
    wrapper.unmount()
  })
  it('参考KG旧档案仅归一新草稿为G，保留公斤计价和原单价，不覆盖历史档案', async () => {
    prepareInk()
    mocks.detail.mockResolvedValue({ data: { material: { materialId: 81, categoryId: 31, materialMeta: 'INK',
      materialName: '黄色基料', unit: 'KG', standardPrice: 120, widthMm: 100, grammage: 50, defaultWarehouseId: 103,
      measurementPolicyJson: JSON.stringify({ physicalUnit: 'KG', priceUnit: 'KG', mode: 'SAME' }) },
      attributes: {}, tags: [], configuration: inkConfig() } })
    const wrapper = create({ scope: 'INK', quickInk: true, presetData: { materialName: '黑色基料' } })
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    await state.selectReferenceMaterial(81)
    await flushPromises()
    expect(mocks.detail).toHaveBeenCalledWith(81, 'INK')
    expect(state.form.materialId).toBeUndefined()
    expect(state.form.materialName).toBe('黑色基料')
    expect(state.form.measurementPolicy).toEqual({ physicalUnit: 'G', priceUnit: 'KG', mode: 'GRAM_KILOGRAM' })
    expect(state.form.standardPrice).toBe(120)
    expect(state.form.grammage).toBeNull()
    expect(state.form.widthMm).toBeNull()
    expect(state.form.defaultWarehouseId).toBe(103)
    await state.save()
    expect(mocks.save).toHaveBeenCalledWith(expect.objectContaining({ unit: 'G', standardPrice: 120,
      measurementPolicy: { physicalUnit: 'G', priceUnit: 'KG', mode: 'GRAM_KILOGRAM' } }), 'INK')
    wrapper.unmount()
  })
  it('必填品牌/型号/属性仍在主区，更多可维护供应商与计价', async () => {
    prepareInk()
    const required = inkConfig()
    required.schema.fields[0].required = true
    mocks.configuration.mockResolvedValue({ data: required })
    mocks.requiredFields.mockResolvedValue({ data: { material_grade: false, model: true, color: true, specification: false, brand: true } })
    const wrapper = create({ scope: 'INK', quickInk: true })
    await flushPromises()
    expect(wrapper.find('[data-test="material-model-field"]').exists()).toBe(true)
    const attributes = wrapper.findComponent({ name: 'MaterialAttributeFields' })
    expect(attributes.props('requiredOnly')).toBe(true)
    const state = (wrapper.vm as any).$.setupState
    state.quickMore = true
    await flushPromises()
    expect(wrapper.findComponent({ name: 'SupplierSelector' }).exists()).toBe(true)
    expect(wrapper.findComponent({ name: 'MaterialMeasurementPolicyEditor' }).props('gramPricing')).toBe(true)
    wrapper.unmount()
  })
})
