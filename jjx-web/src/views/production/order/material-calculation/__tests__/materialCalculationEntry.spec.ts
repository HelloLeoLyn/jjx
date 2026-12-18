import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import MaterialCalculationPage from '../index.vue'

const api = vi.hoisted(() => ({
  preview: vi.fn(),
  save: vi.fn(),
  get: vi.fn(),
  message: { error: vi.fn(), success: vi.fn(), warning: vi.fn(), info: vi.fn() },
  confirm: vi.fn(),
}))

vi.mock('@/api/production/materialPlan', () => ({
  previewMaterialPlan: api.preview,
  saveMaterialPlan: api.save,
}))
vi.mock('@/utils/request', () => ({
  default: { get: api.get, post: vi.fn() },
}))
vi.mock('element-plus', async (original) => ({
  ...(await original<typeof import('element-plus')>()),
  ElMessage: api.message,
  ElMessageBox: { confirm: api.confirm },
}))

const ButtonStub = {
  name: 'ElButton',
  props: { disabled: Boolean, loading: Boolean },
  emits: ['click'],
  template:
    '<button :disabled="disabled || loading" @click="$emit(\'click\')"><slot /></button>',
}

const CheckboxStub = {
  name: 'ElCheckbox',
  props: { modelValue: Boolean },
  emits: ['update:modelValue'],
  template:
    '<label><input type="checkbox" :checked="modelValue" @change="$emit(\'update:modelValue\', $event.target.checked)" /><slot /></label>',
}

const stubs = {
  ElButton: ButtonStub,
  ElTag: { template: '<span class="tag"><slot /></span>' },
  ElAlert: { props: ['title'], template: '<div class="alert">{{ title }}</div>' },
  ElCheckbox: CheckboxStub,
  ElForm: { template: '<form><slot /></form>' },
  ElFormItem: {
    props: ['label'],
    template: '<div><span v-if="label">{{ label }}</span><slot /></div>',
  },
  ElSelect: { template: '<select><slot /></select>' },
  ElOption: { props: ['value', 'label'], template: '<option :value="value">{{ label }}</option>' },
  ElTable: { props: ['data'], template: '<div class="table" />' },
  ElTableColumn: true,
  ElInputNumber: { props: ['modelValue'], template: '<input type="number" :value="modelValue" />' },
  ElEmpty: { template: '<div class="empty"><slot /></div>' },
  ElDialog: { props: ['modelValue'], template: '<div><slot /><slot name="footer" /></div>' },
  ElPagination: true,
}

function makePlan(sourceType: 'salesOrder' | 'workOrder') {
  const sales = sourceType === 'salesOrder'
  return {
    sourceType,
    sourceId: 9,
    sourceNo: sales ? 'SO20261218001' : 'WO20261218001',
    productName: '产品一',
    productCode: 'P-001',
    productUnit: 'PCS',
    sourceQuantity: 10,
    bomCode: 'BOM-V1',
    bomVersion: 'V1.0',
    consumptionOrder: ['FINISHED', 'SEMI', 'MATERIAL'],
    semiCoverage: [],
    materialLines: [],
    materialRows: [],
    previewToken: 'a'.repeat(64),
  }
}

beforeEach(() => {
  vi.clearAllMocks()
  api.save.mockResolvedValue({
    data: { savedPlanId: 1, savedReserve: false, savedAt: '2026-12-18 16:00:00' },
  })
  api.get.mockResolvedValue({ data: [] })
})

afterEach(() => {
  document.body.innerHTML = ''
})

async function mountPage(query: Record<string, string>) {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      {
        path: '/production-material/calculation',
        name: 'WorkOrderMaterialCalculationPreview',
        component: { template: '<div />' },
      },
      {
        path: '/production/order',
        name: 'ProductionOrder',
        component: { template: '<div />' },
      },
    ],
  })
  await router.push({ path: '/production-material/calculation', query })
  await router.isReady()
  const wrapper = mount(MaterialCalculationPage, {
    global: {
      plugins: [router],
      stubs,
      directives: { loading: () => {} },
      renderStubDefaultSlot: true,
    },
  })
  await flushPromises()
  await nextTick()
  return wrapper
}

describe('工单用料计算入口与模式（dev-20261218-004）', () => {
  it('销售订单来源自动加载用料方案，不显示生产工单选择器，并显示 submit 测算模式', async () => {
    api.preview.mockResolvedValue({ data: makePlan('salesOrder') })

    const wrapper = await mountPage({ sourceType: 'salesOrder', orderId: '9' })

    expect(api.preview).toHaveBeenCalledWith(
      expect.objectContaining({ sourceType: 'salesOrder', sourceId: 9 })
    )
    expect(api.get).not.toHaveBeenCalledWith('/production/order/list', expect.anything())
    expect(wrapper.find('select').exists()).toBe(false)
    expect(wrapper.text()).toContain('SO20261218001')
    expect(wrapper.text()).toContain('submit 测算模式')
    expect(wrapper.text()).toContain('保存测算方案')
    expect(wrapper.text()).toContain('预占默认不勾选')
    expect(wrapper.text()).toContain('不固定最终生产数量')
  })

  it('用料计算链按成品抵扣后的中间剩余展示，并明确 BOM 版本', async () => {
    const plan = {
      ...makePlan('workOrder'),
      sourceQuantity: 700,
      requestedQuantity: 700,
      finishedConsume: 120,
      semiDemandQuantity: 580,
      semiCoveredQuantity: 340,
      remainingProductionQuantity: 240,
      finished: {
        demandQuantity: 700,
        stockOnHand: 120,
        stockReserved: 0,
        safeStock: 0,
        safeStockDeducted: false,
        availableForDemand: 120,
        allocatedStock: 120,
        productionQtyExact: '580/1',
        productionQtyApprox: 580,
      },
      semiConsume: {},
      materialLines: [],
    }
    api.preview.mockResolvedValue({ data: plan })

    const wrapper = await mountPage({ sourceType: 'workOrder', orderId: '9' })
    const text = wrapper.text()

    expect(text).toContain('用料计算链')
    expect(text).toContain('BOM版本')
    expect(text).toContain('BOM-V1')
    expect(text).toContain('成品库存抵扣')
    expect(text).toContain('库存 120')
    expect(text).toContain('已预留 0')
    expect(text).toContain('可用 120')
    expect(text).toContain('消耗后需生产 580 PCS')
    expect(text).toContain('最终还需生产 240 PCS')
    expect(text).not.toContain('剩余需生产 240')
  })

  it('预占默认不勾选；未勾选只保存测算，勾选后才传 reserve=true', async () => {
    api.preview.mockResolvedValue({ data: makePlan('salesOrder') })

    const wrapper = await mountPage({ sourceType: 'salesOrder', orderId: '9' })
    const checkbox = wrapper.find('input[type="checkbox"]')
    const saveButton = () =>
      wrapper.findAll('button').find((button) => button.text().includes('保存测算方案'))!

    expect(checkbox.exists()).toBe(true)
    expect((checkbox.element as HTMLInputElement).checked).toBe(false)

    await saveButton().trigger('click')
    await flushPromises()
    expect(api.save).toHaveBeenLastCalledWith(
      expect.objectContaining({ sourceType: 'salesOrder', sourceId: 9, reserve: false })
    )

    await checkbox.setValue(true)
    await flushPromises()
    expect((wrapper.find('input[type="checkbox"]').element as HTMLInputElement).checked).toBe(true)

    await saveButton().trigger('click')
    await flushPromises()
    expect(api.save).toHaveBeenLastCalledWith(expect.objectContaining({ reserve: true }))
  })

  it('生产工单来源保持 execute 执行模式、工单选择器与原提交能力', async () => {
    api.preview.mockResolvedValue({ data: makePlan('workOrder') })

    const wrapper = await mountPage({ sourceType: 'workOrder', orderId: '9' })

    expect(api.preview).toHaveBeenCalledWith(
      expect.objectContaining({ sourceType: 'workOrder', sourceId: 9 })
    )
    expect(wrapper.find('select').exists()).toBe(true)
    expect(wrapper.text()).toContain('execute 执行模式')
    expect(wrapper.text()).toContain('保存执行方案')
  })
})
