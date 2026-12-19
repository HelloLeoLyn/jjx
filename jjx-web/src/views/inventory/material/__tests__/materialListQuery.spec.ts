import { afterEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, shallowMount } from '@vue/test-utils'
import { ElLoading } from 'element-plus'
import MaterialList from '../index.vue'

vi.mock('element-plus/es/components/base/style/css', () => ({}))
vi.mock('element-plus/es/components/button/style/css', () => ({}))
vi.mock('element-plus/es/components/card/style/css', () => ({}))
vi.mock('element-plus/es/components/table/style/css', () => ({}))
vi.mock('element-plus/es/components/table-column/style/css', () => ({}))
vi.mock('element-plus/es/components/tag/style/css', () => ({}))
vi.mock('element-plus/es/components/switch/style/css', () => ({}))
vi.mock('element-plus/es/components/pagination/style/css', () => ({}))
vi.mock('element-plus/es/components/loading/style/css', () => ({}))
vi.mock('element-plus/es/components/message/style/css', () => ({}))
vi.mock('element-plus/es/components/message-box/style/css', () => ({}))
vi.mock('element-plus/es/components/tooltip/style/css', () => ({}))
vi.mock('vue-router', () => ({ useRouter: () => ({}) }))
vi.mock('@/utils/request', () => ({ default: {} }))
vi.mock('@/composables/usePermission', () => ({
  usePermission: () => ({
    hasPermission: () => true,
    hasAnyPermission: () => true,
    hasAllPermissions: () => true,
    hasRole: () => false,
  }),
}))
vi.mock('@/components/common-ui/SearchForm.vue', () => ({
  default: { name: 'SearchForm', props: ['modelValue', 'fields'], template: '<div />' },
}))
vi.mock('@/components/common-ui/Toolbar.vue', () => ({ default: { template: '<div />' } }))
vi.mock('@/components/TagQuerySelect.vue', () => ({ default: { template: '<div />' } }))
vi.mock('@/components/inventory/MaterialFormDialog.vue', () => ({
  default: { template: '<div />' },
}))
vi.mock('@/components/inventory/MaterialDetailDialog.vue', () => ({
  default: { template: '<div />' },
}))
vi.mock('@/components/inventory/MaterialRegenerateDialog.vue', () => ({
  default: { template: '<div />' },
}))
vi.mock('@/components/inventory/MaterialMasterImportDialog.vue', () => ({
  default: { template: '<div />' },
}))
vi.mock('@/api/inventory/materialMaster', () => ({
  materialMasterApi: {
    categories: async () => ({
      data: [
        {
          categoryId: 31,
          categoryCode: 'RAW_INK',
          categoryName: '油墨',
          parentId: 0,
          categoryLevel: 2,
          pathName: '油墨',
          selectable: true,
        },
        {
          categoryId: 29,
          categoryCode: 'RAW_PC',
          categoryName: 'PC',
          parentId: 0,
          categoryLevel: 3,
          pathName: 'PC',
          selectable: true,
        },
      ],
    }),
    dictionaries: async () => ({
      data: {
        material_meta: [
          { code: 'INK', label: '油墨' },
          { code: 'PC', label: 'PC' },
        ],
        color: [],
        form: [],
        brand: [],
      },
    }),
    configuration: async (categoryId: number) => ({
      data: {
        schema: {
          spec_pattern: categoryId === 29 ? { fields: [
            { key: 'thickness_mm', sep: '*', unit: 'μm' },
            { key: 'width', sep: '*' },
            { key: 'length', sep: '*', unit: 'm' },
          ] } : null,
          fields: [
            {
              key: 'component_type',
              label: '元件类型',
              type: 'enum',
              options: [
                { code: 'LED', label: 'LED' },
                { code: 'CONNECTOR', label: '连接器' },
              ],
            },
            { key: 'package', label: '封装', type: 'string', options: null },
            { key: 'thickness_mm', label: '厚度', type: 'decimal', options: null },
          ],
        },
      },
    }),
    exportExcel,
  },
}))
vi.mock('@/components/inventory/materialMasterModel', () => ({
  downloadMaterialBlob: vi.fn(),
  readMeasurementPolicy: () => null,
}))

const { page, exportExcel } = vi.hoisted(() => ({ page: vi.fn(), exportExcel: vi.fn() }))
vi.mock('@/api/inventory/material', () => ({ materialApi: { page } }))

let wrapper: ReturnType<typeof shallowMount> | undefined
afterEach(() => {
  wrapper?.unmount()
  page.mockReset()
  exportExcel.mockReset()
})

describe('物料列表默认查询与业务筛选', () => {
  it('混合品类逐行按字段单位显示尺寸，沿用LWT标签和星号分隔', async () => {
    const dimensions = { widthMm: 315, lengthMm: 1000000, thicknessMm: 0.254, sizeUnit: 'cm' }
    const records = [
      { ...dimensions, categoryId: 29, unit: 'PCS' },
      { ...dimensions, categoryId: 30, unit: 'ROLL' },
      { widthMm: 300, thicknessMm: 0.175 },
    ]
    page.mockResolvedValue({ data: { records, total: records.length } })
    wrapper = shallowMount(MaterialList, { global: { directives: { hasPermi: {}, loading: {} } } })
    await flushPromises()
    const state = wrapper.vm as any
    expect(state.materialSizeText(records[0])).toBe('T254μm*W315mm*L1000m')
    expect(state.materialSizeText(records[1])).toBe('W315mm*L1000000mm*T0.254mm')
    expect(state.materialSizeText(records[2])).toBe('W300mm*T0.175mm')
  })

  it('首屏、搜索和重置不携带归类限制，关键词和品类筛选仍可使用', async () => {
    const requests: Record<string, unknown>[] = []
    page.mockImplementation(async (params) => {
      requests.push({ ...params })
      return { data: { records: [], total: 1606 } }
    })
    wrapper = shallowMount(MaterialList, {
      global: { directives: { hasPermi: {}, loading: {} } },
    })
    await flushPromises()
    expect(requests).toHaveLength(1)
    expect(requests[0]).not.toHaveProperty('masterDataOnly')
    expect(requests[0]).not.toHaveProperty('classStatus')
    // 默认每页条数由 dev-20261024-025 改为 20（本断言原写 50 已过期，dev-20261030-017 修正）
    expect(requests[0].pageSize).toBe(20)

    const search = wrapper.findComponent({ name: 'SearchForm' })
    const fields = search.props('fields') as Array<{ prop: string; options?: unknown[] }>
    expect(fields.some((field) => field.prop === 'masterDataOnly')).toBe(false)
    expect(fields.some((field) => field.prop === 'classStatus')).toBe(false)
    Object.assign(search.props('modelValue'), { keyword: 'PET', categoryId: 29 })
    search.vm.$emit('search')
    await flushPromises()
    expect(requests.at(-1)).toMatchObject({ keyword: 'PET', categoryId: 29 })
    expect(requests.at(-1)).not.toHaveProperty('classStatus')
    search.vm.$emit('reset')
    await flushPromises()
    expect(requests.at(-1)).not.toHaveProperty('classStatus')
    expect(requests.at(-1)?.keyword).toBe('')
    expect(requests.at(-1)?.categoryId).toBeUndefined()
    expect(requests.at(-1)).not.toHaveProperty('masterDataOnly')
  })

  it('选中品类后按模板生成属性筛选，提交聚合为 attributeFilters（dev-20261030-019）', async () => {
    const requests: Record<string, unknown>[] = []
    page.mockImplementation(async (params) => {
      requests.push({ ...params })
      return { data: { records: [], total: 1 } }
    })
    wrapper = shallowMount(MaterialList, {
      global: { directives: { hasPermi: {}, loading: {} } },
    })
    await flushPromises()
    const search = wrapper.findComponent({ name: 'SearchForm' })
    // 没选品类：没有属性筛选项，也不带 attributeFilters
    expect(requests[0].attributeFilters).toBe('')
    expect((search.props('fields') as Array<{ prop: string }>).some((field) => field.prop.startsWith('attr__'))).toBe(false)
    // 选了品类：按模板出现枚举属性（封装/厚度这类非枚举不进筛选）
    Object.assign(search.props('modelValue'), { categoryId: 29 })
    await flushPromises()
    const fields = search.props('fields') as Array<{
      prop: string
      label?: string
      options?: Array<{ value: unknown; label: string }>
    }>
    const componentType = fields.find((field) => field.prop === 'attr__component_type')
    expect(componentType?.label).toBe('元件类型')
    expect(componentType?.options).toEqual([
      { value: 'LED', label: 'LED' },
      { value: 'CONNECTOR', label: '连接器' },
    ])
    expect(fields.some((field) => field.prop === 'attr__package')).toBe(false)
    expect(fields.some((field) => field.prop === 'attr__thickness_mm')).toBe(false)
    Object.assign(search.props('modelValue'), { 'attr__component_type': 'LED' })
    search.vm.$emit('search')
    await flushPromises()
    const latest = requests.at(-1) as Record<string, unknown>
    expect(latest.attributeFilters).toBe('[{"key":"component_type","value":"LED"}]')
    // 动态字段本身不提交
    expect(latest).not.toHaveProperty('attr__component_type')
    search.vm.$emit('reset')
    await flushPromises()
    expect((requests.at(-1) as Record<string, unknown>).attributeFilters).toBe('')
  })

  it('颜色多选筛选提交为 JSON 文本列表，重置为空', async () => {
    const requests: Record<string, unknown>[] = []
    page.mockImplementation(async (params) => {
      requests.push({ ...params })
      return { data: { records: [], total: 0 } }
    })
    wrapper = shallowMount(MaterialList, {
      global: { directives: { hasPermi: {}, loading: {} } },
    })
    await flushPromises()
    const search = wrapper.findComponent({ name: 'SearchForm' })
    const fields = search.props('fields') as Array<{ prop: string; multiple?: boolean }>
    expect(fields.find((field) => field.prop === 'color')?.multiple).toBe(true)
    Object.assign(search.props('modelValue'), { color: ['红', '黄绿'] })
    search.vm.$emit('search')
    await flushPromises()
    expect((requests.at(-1) as Record<string, unknown>).color).toBe('["红","黄绿"]')
    search.vm.$emit('reset')
    await flushPromises()
    expect((requests.at(-1) as Record<string, unknown>).color).toBe('')
  })

  it('创建时间范围拆成后端两个日期参数，批次控制/低库存原样提交（dev-20261030-018）', async () => {
    const requests: Record<string, unknown>[] = []
    page.mockImplementation(async (params) => {
      requests.push({ ...params })
      return { data: { records: [], total: 0 } }
    })
    wrapper = shallowMount(MaterialList, {
      global: { directives: { hasPermi: {}, loading: {} } },
    })
    await flushPromises()
    const search = wrapper.findComponent({ name: 'SearchForm' })
    const fields = search.props('fields') as Array<{ prop: string; type?: string }>
    for (const prop of ['batchControl', 'lowStock', 'createTimeRange']) {
      expect(fields.some((field) => field.prop === prop)).toBe(true)
    }
    expect(fields.find((field) => field.prop === 'createTimeRange')?.type).toBe('daterange')
    Object.assign(search.props('modelValue'), {
      batchControl: true,
      lowStock: true,
      createTimeRange: ['2026-10-01', '2026-10-30'],
    })
    search.vm.$emit('search')
    await flushPromises()
    const latest = requests.at(-1) as Record<string, unknown>
    expect(latest.batchControl).toBe(true)
    expect(latest.lowStock).toBe(true)
    expect(latest.createTimeStart).toBe('2026-10-01')
    expect(latest.createTimeEnd).toBe('2026-10-30')
    // 日期范围本身不提交
    expect(latest).not.toHaveProperty('createTimeRange')
    search.vm.$emit('reset')
    await flushPromises()
    const reset = requests.at(-1) as Record<string, unknown>
    expect(reset.createTimeStart).toBe('')
    expect(reset.createTimeEnd).toBe('')
  })

  it('库存入口请求显式排除油墨，油墨入口不排除（dev-20261219-017）', async () => {
    const requests: Record<string, unknown>[] = []
    page.mockImplementation(async (params) => {
      requests.push({ ...params })
      return { data: { records: [], total: 0 } }
    })
    wrapper = shallowMount(MaterialList, {
      global: { directives: { hasPermi: {}, loading: {} } },
    })
    await flushPromises()
    expect(requests[0].excludeInk).toBe(true)

    wrapper.unmount()
    requests.length = 0
    wrapper = shallowMount(MaterialList, {
      props: { scope: 'INK' },
      global: { directives: { hasPermi: {}, loading: {} } },
    })
    await flushPromises()
    expect(requests[0].excludeInk).toBe(false)
    const fields = wrapper.findComponent({ name: 'SearchForm' }).props('fields') as Array<{
      prop: string
    }>
    expect(fields.some((field) => field.prop === 'materialMeta')).toBe(false)
  })

  it('库存入口筛选不展示油墨品类/材质选项，油墨入口保留（dev-20261219-017）', async () => {
    page.mockResolvedValue({ data: { records: [], total: 0 } })
    wrapper = shallowMount(MaterialList, {
      global: { directives: { hasPermi: {}, loading: {} } },
    })
    await flushPromises()
    const fields = wrapper.findComponent({ name: 'SearchForm' }).props('fields') as Array<{
      prop: string
      options?: Array<{ value: unknown; label: string }>
    }>
    const categoryField = fields.find((field) => field.prop === 'categoryId')
    const metaField = fields.find((field) => field.prop === 'materialMeta')
    expect(categoryField?.options?.some((option) => option.value === 31)).toBe(false)
    expect(categoryField?.options?.some((option) => option.value === 29)).toBe(true)
    expect(metaField?.options?.some((option) => option.value === 'INK')).toBe(false)
    expect(metaField?.options?.some((option) => option.value === 'PC')).toBe(true)

    wrapper.unmount()
    wrapper = shallowMount(MaterialList, {
      props: { scope: 'INK' },
      global: { directives: { hasPermi: {}, loading: {} } },
    })
    await flushPromises()
    const inkFields = wrapper.findComponent({ name: 'SearchForm' }).props('fields') as Array<{
      prop: string
      options?: Array<{ value: unknown; label: string }>
    }>
    expect(
      inkFields
        .find((field) => field.prop === 'categoryId')
        ?.options?.some((option) => option.value === 31)
    ).toBe(true)
  })

  it('库存入口导出携带 excludeInk，油墨入口为 false（dev-20261219-017）', async () => {
    page.mockResolvedValue({ data: { records: [], total: 0 } })
    const close = vi.fn()
    const loadingSpy = vi.spyOn(ElLoading, 'service').mockReturnValue({ close } as any)
    exportExcel.mockResolvedValue(new Blob())
    wrapper = shallowMount(MaterialList, {
      global: { directives: { hasPermi: {}, loading: {} } },
    })
    await flushPromises()
    ;(wrapper.vm as any).handleExport()
    await flushPromises()
    expect(exportExcel).toHaveBeenLastCalledWith(expect.objectContaining({ excludeInk: true }))

    wrapper.unmount()
    wrapper = shallowMount(MaterialList, {
      props: { scope: 'INK' },
      global: { directives: { hasPermi: {}, loading: {} } },
    })
    await flushPromises()
    ;(wrapper.vm as any).handleExport()
    await flushPromises()
    expect(exportExcel).toHaveBeenLastCalledWith(expect.objectContaining({ excludeInk: false }))
    expect(close).toHaveBeenCalled()
    loadingSpy.mockRestore()
  })
})
