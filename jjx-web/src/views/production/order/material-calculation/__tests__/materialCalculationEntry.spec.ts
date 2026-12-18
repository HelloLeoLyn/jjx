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
  ElCollapse: { props: ['modelValue'], template: '<div><slot /></div>' },
  ElCollapseItem: {
    props: ['title', 'name'],
    template: '<div><span>{{ title }}</span><slot /></div>',
  },
  ElPagination: true,
}

function makePlan(sourceType: 'salesOrder' | 'workOrder' | 'productionPlan') {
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

  it('用料计算链展示成品抵扣后需生产量、BOM版本和第3步材料抵扣表', async () => {
    const plan = {
      ...makePlan('workOrder'),
      sourceQuantity: 700,
      requestedQuantity: 700,
      finishedConsume: 120,
      semiDemandQuantity: 580,
      semiCoveredQuantity: 125,
      remainingProductionQuantity: 455,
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
      semiProjectCoverage: [
        { projectId: 17, projectName: '面板', demandQty: 580, semiCoveredQty: 175, remainingQty: 405 },
        { projectId: 20, projectName: '面板背胶', demandQty: 580, semiCoveredQty: 165, remainingQty: 415 },
      ],
      semiCoverage: [
        {
          materialId: 2039,
          materialCode: 'SFG-GF-001-MEOO-101-104-112-113',
          materialName: '四项目整组',
          projectIds: [17],
          projectNames: ['面板'],
          allocatedQty: 175,
          stockAvailable: 175,
        },
        {
          materialId: 2038,
          materialCode: 'SFG-GF-001-MEOO-107',
          materialName: '未使用半成品',
          projectIds: [17],
          projectNames: ['面板'],
          allocatedQty: 0,
          stockAvailable: 10,
        },
      ],
      materialRows: [
        {
          rowKey: '10:15',
          level: 1,
          processId: 17,
          processName: '面板',
          materialId: 2021,
          materialCode: 'RM000001',
          materialName: 'PC-800',
          baseQty: 1,
          moduleQty: 6,
          demand: 67.5,
          qtyNeeded: 67.5,
          substitute: false,
        },
      ],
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
    expect(text).toContain('BOM物料半成品材料抵扣')
    expect(text).toContain('半成品按项目逐项抵扣材料')
    expect(text).toContain('查看半成品库存')
    expect(text).not.toContain('调整半成品')
    expect(text).not.toContain('最终还需生产')
    expect(text).not.toContain('剩余需生产 240')

    const vm = wrapper.vm as any
    expect(vm.materialDeductionRows).toHaveLength(1)
    expect(vm.materialDeductionRows[0].productSpecQty).toBe(580)
    expect(vm.materialDeductionRows[0].semiDeductQty).toBe(175)
    expect(vm.materialDeductionRows[0].afterSemiQty).toBe(405)
    expect(vm.materialDeductionRows[0].integerQty).toBe(68)
    vm.toggleDeduction(vm.materialDeductionRows[0])
    await nextTick()
    expect(vm.deductionDisplayRows[1]._detail).toBe(true)
    expect(vm.deductionDisplayRows[1].detailRows).toHaveLength(2)
    expect(vm.deductionDisplayRows[1].detailRows[0].allocatedQty).toBe(175)
    expect(vm.semiConsumeInputs['2039']).toBe(175)
    expect(vm.semiConsumeInputs['2038']).toBe(0)

    vm.semiConsumeInputs['2039'] = 100
    await nextTick()
    const recalcButton = wrapper
      .findAll('button')
      .find((button) => button.text().includes('按调整重新测算'))!
    await recalcButton.trigger('click')
    await flushPromises()
    expect(api.preview).toHaveBeenLastCalledWith(
      expect.objectContaining({
        semiConsume: expect.objectContaining({ '2038': 0, '2039': 100 }),
      })
    )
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
  it('计划携带拆分数量与锁定版本，只能临时重算，返回原转工单草稿', async () => {
    api.preview.mockResolvedValue({ data: {
      ...makePlan('productionPlan'), sourceNo: 'PM261218001', sourceQuantity: 300,
      requestedQuantity: 300, workSpecVersionNo: 'V1.2',
    } })
    const wrapper = await mountPage({ sourceType: 'productionPlan', orderId: '9',
      requestedQuantity: '300', demandDate: '2026-12-20', conversionDraft: 'draft-123' })
    expect(api.preview).toHaveBeenCalledWith(expect.objectContaining({ sourceType: 'productionPlan',
      sourceId: 9, requestedQuantity: 300, demandDate: '2026-12-20' }))
    expect(wrapper.find('select').exists()).toBe(false)
    expect(wrapper.find('.save-bar').exists()).toBe(false)
    expect(wrapper.find('.action-bar').exists()).toBe(false)
    expect(wrapper.text()).toContain('计划用料预览')
    expect(wrapper.text()).toContain('V1.2')
    expect(wrapper.text()).not.toContain('保存执行方案')
    expect(wrapper.text()).not.toContain('生成领料单（出库草稿）')
    const vm = wrapper.vm as any
    vm.finishedConsumeInput = 10
    await vm.recalculate()
    expect(api.preview).toHaveBeenLastCalledWith(expect.objectContaining({ requestedQuantity: 300, finishedConsume: 10 }))
    await vm.savePlan()
    await vm.refreshForPick()
    await vm.submitAllocations()
    expect(api.save).not.toHaveBeenCalled()
    await wrapper.findAll('button').find(button => button.text().includes('返回转工单'))!.trigger('click')
    await flushPromises()
    expect(vm.$router.currentRoute.value.path).toBe('/production/order')
    expect(vm.$router.currentRoute.value.query.conversionDraft).toBe('draft-123')
    wrapper.unmount()
  })

})
