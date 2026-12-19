import { afterEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, shallowMount } from '@vue/test-utils'
import MaterialList from '@/views/inventory/material/index.vue'
import StockList from '@/views/inventory/stock/index.vue'
import StocktakeList from '@/views/inventory/stocktake/index.vue'

const mocks = vi.hoisted(() => ({
  page: vi.fn(),
  updateStatus: vi.fn(),
  delete: vi.fn(),
  stocktakeList: vi.fn(),
  stocktakeGetById: vi.fn(),
  stocktakeCreate: vi.fn(),
  stocktakeStart: vi.fn(),
  stocktakeInput: vi.fn(),
  stocktakeCalculate: vi.fn(),
  stocktakeConfirm: vi.fn(),
  stocktakeProcess: vi.fn(),
  stocktakeClose: vi.fn(),
  stockList: vi.fn(),
  stockSummary: vi.fn(),
  stockAlert: vi.fn(),
  stockWarehouses: vi.fn(),
  stockLocations: vi.fn(),
  warehouseEnabled: vi.fn(),
  permissions: [] as string[],
}))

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
vi.mock('element-plus/es/components/dialog/style/css', () => ({}))
vi.mock('element-plus/es/components/drawer/style/css', () => ({}))
vi.mock('element-plus/es/components/input-number/style/css', () => ({}))
vi.mock('vue-router', () => ({ useRouter: () => ({ push: vi.fn() }) }))
vi.mock('@/utils/request', () => ({ default: {} }))

vi.mock('@/composables/usePermission', () => ({
  usePermission: () => {
    const has = (permission: string) =>
      mocks.permissions.includes('*') || mocks.permissions.includes(permission)
    return {
      hasPermission: has,
      hasAnyPermission: (permissions: string[]) => permissions.some(has),
      hasAllPermissions: (permissions: string[]) => permissions.every(has),
      hasRole: () => false,
    }
  },
}))

vi.mock('@/components/common-ui/SearchForm.vue', () => ({
  default: {
    name: 'SearchForm',
    props: ['modelValue', 'fields'],
    template: '<div />',
  },
}))
vi.mock('@/components/common-ui/Toolbar.vue', () => ({
  default: {
    name: 'Toolbar',
    props: ['buttons', 'selectedCount', 'showBatchBar'],
    template: '<div />',
  },
}))
vi.mock('@/components/TagQuerySelect.vue', () => ({ default: { template: '<div />' } }))
vi.mock('@/components/Selector/SupplierSelector.vue', () => ({ default: { template: '<div />' } }))
vi.mock('@/components/inventory/MaterialFormDialog.vue', () => ({
  default: { name: 'MaterialFormDialog', props: ['modelValue', 'materialId', 'copyFromId', 'scope', 'presetData'], template: '<div />' },
}))
vi.mock('@/components/inventory/MaterialDetailDialog.vue', () => ({ default: { template: '<div />' } }))
vi.mock('@/components/inventory/MaterialRegenerateDialog.vue', () => ({ default: { template: '<div />' } }))
vi.mock('@/components/inventory/MaterialMasterImportDialog.vue', () => ({ default: { template: '<div />' } }))
vi.mock('@/components/inventory/StockImportDialog.vue', () => ({ default: { template: '<div />' } }))
vi.mock('@/components/inventory/StockBatchImportDialog.vue', () => ({ default: { template: '<div />' } }))
vi.mock('@/components/inventory/StockDetailDialog.vue', () => ({ default: { template: '<div />' } }))
vi.mock('@/components/inventory/InventoryMigrationDialog.vue', () => ({ default: { template: '<div />' } }))
vi.mock('@/components/inventory/QuickStocktakeDialog.vue', () => ({ default: { template: '<div />' } }))
vi.mock('@/views/product/list/components/ProductDetailDialog.vue', () => ({ default: { template: '<div />' } }))
vi.mock('@/views/inventory/stock/StockSearchForm.vue', () => ({
  default: { name: 'StockSearchForm', props: ['modelValue', 'scope'], template: '<div />' },
}))

vi.mock('@/api/inventory/materialMaster', () => ({
  materialMasterApi: {
    categories: async () => ({ data: [] }),
    dictionaries: async () => ({ data: {} }),
    configuration: async () => ({ data: { schema: { fields: [] } } }),
  },
}))
vi.mock('@/api/inventory/material', () => ({
  materialApi: {
    page: mocks.page,
    updateStatus: mocks.updateStatus,
    delete: mocks.delete,
  },
}))
vi.mock('@/api/inventory/warehouse', () => ({
  warehouseApi: {
    getAllEnabled: mocks.warehouseEnabled,
  },
}))
vi.mock('@/api/inventory/stock', () => ({
  stockApi: {
    list: mocks.stockList,
    summary: mocks.stockSummary,
    getAlertInfo: mocks.stockAlert,
    warehouses: mocks.stockWarehouses,
    locations: mocks.stockLocations,
  },
}))
vi.mock('@/api/inventory/stocktake', () => ({
  stocktakeApi: {
    list: mocks.stocktakeList,
    getById: mocks.stocktakeGetById,
    create: mocks.stocktakeCreate,
    start: mocks.stocktakeStart,
    inputData: mocks.stocktakeInput,
    calculateDiff: mocks.stocktakeCalculate,
    confirmResult: mocks.stocktakeConfirm,
    processDiff: mocks.stocktakeProcess,
    close: mocks.stocktakeClose,
  },
}))
vi.mock('@/utils/format', () => ({
  formatNumber: (value: unknown) => String(value ?? 0),
  formatCurrency: (value: unknown) => String(value ?? 0),
}))

let wrapper: ReturnType<typeof shallowMount> | undefined
afterEach(() => {
  wrapper?.unmount()
  wrapper = undefined
  Object.values(mocks).forEach((mock) => {
    if (typeof mock === 'function') (mock as any).mockReset()
  })
  mocks.permissions = []
})

function mountMaterial(scope?: 'INK') {
  return shallowMount(MaterialList, {
    props: scope ? { scope } : {},
    global: { directives: { hasPermi: {}, loading: {} } },
  })
}

describe('油墨原料入口复用库存页面（scope 过滤与按钮权限）', () => {
  it('油墨原料档案只请求 INK 范围，筛选不含材质，新增按钮切到 ink:edit，表单预设 INK/G', async () => {
    mocks.permissions = ['ink:view', 'ink:edit']
    mocks.page.mockResolvedValue({ data: { records: [], total: 0 } })
    mocks.warehouseEnabled.mockResolvedValue({ data: [] })
    wrapper = mountMaterial('INK')
    await flushPromises()

    expect(mocks.page.mock.calls[0][1]).toBe('INK')
    const search = wrapper.findComponent({ name: 'SearchForm' })
    const fields = search.props('fields') as Array<{ prop: string }>
    expect(fields.some((field) => field.prop === 'materialMeta')).toBe(false)
    const toolbar = wrapper.findComponent({ name: 'Toolbar' })
    const buttons = toolbar.props('buttons') as Array<{ key: string; permission?: string }>
    expect(buttons).toHaveLength(1)
    expect(buttons[0]).toMatchObject({ key: 'add', permission: 'ink:edit' })
    expect((wrapper.vm as any).editPerms).toEqual(['ink:edit'])
    expect((wrapper.vm as any).dialogPresetData).toEqual({ materialMeta: 'INK', unit: 'G' })
    expect(wrapper.text()).toContain('油墨原料档案')
  })

  it('库存入口默认行为不变：不传 scope、保留材质筛选与 inventory 权限、表单不预设 INK', async () => {
    mocks.permissions = ['inventory:material:view', 'inventory:material:add', 'inventory:material:edit']
    mocks.page.mockResolvedValue({ data: { records: [], total: 0 } })
    mocks.warehouseEnabled.mockResolvedValue({ data: [] })
    wrapper = mountMaterial()
    await flushPromises()

    expect(mocks.page.mock.calls[0][1]).toBeUndefined()
    const search = wrapper.findComponent({ name: 'SearchForm' })
    const fields = search.props('fields') as Array<{ prop: string }>
    expect(fields.some((field) => field.prop === 'materialMeta')).toBe(true)
    const toolbar = wrapper.findComponent({ name: 'Toolbar' })
    const buttons = toolbar.props('buttons') as Array<{ key: string; permission?: string }>
    expect(buttons.some((button) => button.key === 'add' && button.permission === 'inventory:material:add')).toBe(true)
    expect(buttons.some((button) => button.permission === 'ink:edit')).toBe(false)
    expect((wrapper.vm as any).editPerms).toEqual(['inventory:material:edit'])
    expect((wrapper.vm as any).dialogPresetData).toBeUndefined()
    expect(wrapper.text()).not.toContain('油墨原料档案')
  })

  it('油墨原料库存传 scope=INK 且只走 WH-INK，库存调整入口在油墨范围关闭', async () => {
    mocks.permissions = ['ink:view', 'ink:issue']
    mocks.stockList.mockResolvedValue({ data: { records: [], total: 0 } })
    mocks.stockSummary.mockResolvedValue({
      data: {
        totalQuantity: 0,
        totalReservedQuantity: 0,
        totalAvailableQuantity: 0,
        totalCost: 0,
        materialCount: 0,
      },
    })
    wrapper = shallowMount(StockList, {
      props: { scope: 'INK', transactionPath: '/ink/raw/transaction' } as any,
      global: { directives: { hasPermi: {}, loading: {} } },
    })
    await flushPromises()

    expect(mocks.stockList.mock.calls[0][1]).toBe('INK')
    expect(mocks.stockSummary.mock.calls[0][1]).toBe('INK')
    expect(mocks.stockAlert).not.toHaveBeenCalled()
    expect((wrapper.vm as any).canAdjust).toBe(false)
    expect((wrapper.vm as any).transactionPerms).toEqual(['ink:view'])
    expect(wrapper.text()).toContain('油墨原料库存')
  })

  it('油墨原料盘点传 scope=INK，写操作按钮权限切到 ink:issue，默认盘点权限不变', async () => {
    mocks.permissions = ['ink:view', 'ink:issue']
    mocks.stocktakeList.mockResolvedValue({ data: { records: [], total: 0 } })
    mocks.warehouseEnabled.mockResolvedValue({
      data: [
        { warehouseId: 2, warehouseCode: 'WH-RAW', warehouseName: '原料仓' },
        { warehouseId: 3, warehouseCode: 'WH-INK', warehouseName: '油墨仓' },
      ],
    })
    wrapper = shallowMount(StocktakeList, {
      props: { scope: 'INK' } as any,
      global: { directives: { hasPermi: {}, loading: {} } },
    })
    await flushPromises()

    expect(mocks.stocktakeList.mock.calls[0][1]).toBe('INK')
    expect(mocks.stocktakeList.mock.calls[0][0]).toMatchObject({ warehouseId: '3' })
    expect((wrapper.vm as any).canIssue).toBe(true)
    expect((wrapper.vm as any).confirmPerms).toEqual(['ink:issue'])
    expect(wrapper.text()).toContain('油墨原料盘点')
  })
})
