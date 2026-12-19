import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { defineComponent, nextTick } from 'vue'
import Panel from '../components/IqcWorkbenchPanel.vue'
import MaterialTable from '../components/IqcMaterialTable.vue'
import StageBar from '@/components/InspectionStageBar.vue'
import {
  InboundOrderStatusEnum as Order,
  InspectionResultEnum as Result,
} from '@/enums/inventory/InboundEnum'
import { InspectionResult, QualityReviewStatus as Review } from '@/enums/quality/InspectionEnum'

const api = vi.hoisted(() => ({
  getById: vi.fn(),
  getIqcWorkbench: vi.fn(),
  submitApprove: vi.fn(),
  batchApproveInspectionItems: vi.fn(),
  push: vi.fn(),
  confirm: vi.fn(),
  alert: vi.fn(),
}))
const auth = vi.hoisted(() => ({ permissions: new Set<string>() }))
vi.mock('vue-router', () => ({ useRouter: () => ({ push: api.push }) }))
vi.mock('@/api/inventory/inbound', () => ({ inboundApi: api }))
vi.mock('@/api/inventory/iqc', () => ({ iqcApi: {} }))
vi.mock('@/api/quality/lot', () => ({ qualityLotApi: { history: vi.fn() } }))
vi.mock('@/directives', () => ({
  hasPermi: (p: string | string[]) =>
    (Array.isArray(p) ? p : [p]).some((x) => auth.permissions.has(x)),
}))
vi.mock('element-plus', async (importOriginal) => ({
  ...(await importOriginal<typeof import('element-plus')>()),
  ElMessage: { warning: vi.fn(), success: vi.fn(), info: vi.fn(), error: vi.fn() },
  ElMessageBox: { confirm: api.confirm, alert: api.alert },
}))
vi.mock('@/views/inventory/inbound/components/IqcReviewDialog.vue', () => ({
  default: { template: '<div />' },
}))
vi.mock('@/views/inventory/inbound/components/IqcQuarantineDialog.vue', () => ({
  default: { template: '<div />' },
}))
vi.mock('../components/MaterialChecksDialog.vue', () => ({ default: { template: '<div />' } }))
vi.mock('../components/BatchLineageDrawer.vue', () => ({ default: { template: '<div />' } }))
vi.mock('../components/QualityHistoryDrawer.vue', () => ({ default: { template: '<div />' } }))
vi.mock('../components/DispositionHistoryDialog.vue', () => ({ default: { template: '<div />' } }))
const wrappers: ReturnType<typeof mount>[] = []
const row = (id: number, extra = {}) => ({
  itemId: String(id),
  materialCode: `M${id}`,
  materialName: `材料${id}`,
  quantity: 100,
  qualifiedQuantity: 0,
  rejectedQuantity: 0,
  acceptedQuantity: 0,
  inspectionResult: '',
  inspectionItems: [{ checkItem: '外观', result: InspectionResult.PASS }],
  rejectReason: '',
  unit: 'PCS',
  reviewStatus: Review.DRAFT,
  remainingDispositionQuantity: 0,
  ...extra,
})
const filled = (id: number, extra = {}) =>
  row(id, { qualifiedQuantity: 100, inspectionResult: Result.PASS.value, ...extra })
async function render(mode = 'handle') {
  const wrapper = mount(Panel, {
    props: { inboundId: '12', mode: mode as 'handle' | 'view' },
    global: {
      directives: { loading: () => {} },
      stubs: {
        ElCard: { template: '<section><header><slot name="header" /></header><slot /></section>' },
        ElButton: {
          props: ['disabled', 'loading'],
          template: '<button :disabled="disabled || loading"><slot /></button>',
        },
        ElTag: { template: '<span><slot /></span>' },
        IqcMaterialTable: defineComponent({
          props: ['rows', 'canEdit', 'canJudge', 'canDispose', 'orderStatus'],
          emits: ['selection-change', 'review', 'edit', 'open-lot'],
          setup(_, { expose }) {
            expose({ clearSelection: vi.fn() })
            return {}
          },
          template: '<div data-testid="materials" />',
        }),
      },
    },
  })
  wrappers.push(wrapper)
  await flushPromises()
  return { wrapper, state: (wrapper.vm as any).$.setupState }
}
const button = (wrapper: ReturnType<typeof mount>, label: string) =>
  wrapper.findAll('button').find((x) => x.text() === label)!
beforeEach(() => {
  vi.clearAllMocks()
  auth.permissions = new Set([
    'quality:lot:inspect',
    'quality:lot:judge',
    'quality:ncr:dispose',
    'inventory:inbound:confirm',
  ])
  api.getById.mockResolvedValue({
    data: {
      inboundId: '12',
      inboundNo: 'IN-12',
      sourceNo: 'PO-12',
      status: Order.PENDING.value,
      supplierName: '供应商',
      items: [],
    },
  })
  api.getIqcWorkbench.mockResolvedValue({ data: { inbound: { items: [] }, lots: [] } })
  api.submitApprove.mockResolvedValue({ data: true })
  api.confirm.mockResolvedValue(true)
  api.alert.mockResolvedValue(true)
})
afterEach(() => wrappers.splice(0).forEach((w) => w.unmount()))

describe('来料检验工作区交互', () => {
  it('0/3 未录提交禁用且提示原因，普通待录行无红底', async () => {
    const { wrapper, state } = await render()
    state.workRows = [row(1), row(2), row(3)]
    await nextTick()
    expect(button(wrapper, '提交检验').attributes('disabled')).toBeDefined()
    expect(wrapper.text()).toContain('还有 3 行未完成')
    expect(wrapper.getComponent(StageBar).props('current')).toBe(0)
    expect(state.rowClassName({ row: state.workRows[0] })).toBe('')
    await button(wrapper, '提交检验').trigger('click')
    expect(api.submitApprove).not.toHaveBeenCalled()
  })
  it('全部录完进入待提交，点击提交仍传完整原接口且仅一次', async () => {
    const { wrapper, state } = await render()
    state.workRows = [filled(1), filled(2)]
    await nextTick()
    expect(button(wrapper, '提交检验').attributes('disabled')).toBeUndefined()
    expect(wrapper.getComponent(StageBar).props('current')).toBe(1)
    await button(wrapper, '提交检验').trigger('click')
    await flushPromises()
    expect(api.submitApprove).toHaveBeenCalledTimes(1)
    expect(api.submitApprove.mock.calls[0][1].items).toEqual(
      expect.arrayContaining([
        expect.objectContaining({
          itemId: '1',
          acceptedQuantity: 100,
          inspectionResult: Result.PASS.value,
        }),
      ])
    )
  })
  it('直接触发提交也不能绕过未判定校验', async () => {
    const { state } = await render()
    state.workRows = [filled(1, { inspectionResult: '' })]
    await state.submitInspection()
    expect(api.submitApprove).not.toHaveBeenCalled()
    expect(api.alert).toHaveBeenCalled()
  })
  it('批量判合格仅处理选中可编辑行，混合待复核行保持锁定', async () => {
    const { wrapper, state } = await render()
    state.workRows = [row(1), filled(2, { reviewStatus: Review.PENDING })]
    wrapper.getComponent(MaterialTable).vm.$emit('selection-change', state.workRows)
    await nextTick()
    await button(wrapper, '批量判合格（已选 1 行）').trigger('click')
    expect(state.workRows[0].qualifiedQuantity).toBe(100)
    expect(state.rowCanEdit(state.workRows[1])).toBe(false)
    expect(wrapper.text()).toContain('批量通过复核（1 行）')
    expect(wrapper.getComponent(StageBar).props('hint')).toContain('待复核 1')
  })
  it('取消选择保留记录；重置所选检验需要确认', async () => {
    const { wrapper, state } = await render()
    const item = filled(1)
    state.workRows = [item]
    state.selectedRows = [item]
    await nextTick()
    await button(wrapper, '取消选择').trigger('click')
    expect(state.workRows[0].qualifiedQuantity).toBe(100)
    state.selectedRows = state.workRows
    await nextTick()
    api.confirm.mockRejectedValueOnce('cancel')
    await button(wrapper, '重置所选检验').trigger('click')
    await flushPromises()
    expect(state.workRows[0].qualifiedQuantity).toBe(100)
    api.confirm.mockResolvedValueOnce(true)
    await button(wrapper, '重置所选检验').trigger('click')
    await flushPromises()
    expect(state.workRows[0].qualifiedQuantity).toBe(0)
  })
  it('只读模式不出现录入、批量复核或处置写入口', async () => {
    const { wrapper, state } = await render('view')
    state.workRows = [filled(1, { reviewStatus: Review.PENDING })]
    state.selectedRows = state.workRows
    await nextTick()
    expect(button(wrapper, '提交检验')).toBeUndefined()
    expect(wrapper.text()).not.toContain('批量通过复核')
    expect(wrapper.getComponent(MaterialTable).props()).toMatchObject({
      canJudge: false,
      canDispose: false,
    })
    await state.submitInspection()
    expect(api.submitApprove).not.toHaveBeenCalled()
  })
  it('无检验权限仍显示真实待录数量，不能提交', async () => {
    auth.permissions.clear()
    const { wrapper, state } = await render()
    state.workRows = [row(1)]
    await nextTick()
    expect(wrapper.getComponent(StageBar).props('hint')).toContain('待录入 1')
    expect(button(wrapper, '提交检验')).toBeUndefined()
  })
  it('全部复核后导航入库，已完成后隐藏确认入口，摘要不合并异种单位', async () => {
    const { wrapper, state } = await render()
    state.workRows = [
      filled(1, { reviewStatus: Review.APPROVED }),
      filled(2, { unit: 'KG', reviewStatus: Review.APPROVED }),
    ]
    await nextTick()
    await button(wrapper, '去确认入库').trigger('click')
    expect(api.push).toHaveBeenCalledWith({ path: '/inventory/inbound', query: { bizId: '12' } })
    expect(wrapper.text()).not.toContain('整单收货')
    state.selectedInbound.orderStatus = Order.COMPLETED.value
    await nextTick()
    expect(button(wrapper, '去确认入库')).toBeUndefined()
    expect(wrapper.getComponent(StageBar).props('current')).toBe(4)
  })
  it('后台仅创建了待检批不等于已录完，加载保留单位并阻断空判定', async () => {
    api.getIqcWorkbench.mockResolvedValueOnce({
      data: {
        inbound: {
          items: [{ itemId: '1', lotId: 1, materialName: '胶带', quantity: 100, unit: 'M' }],
        },
        lots: [{ lotId: 1, result: InspectionResult.PENDING, reviewStatus: Review.DRAFT }],
      },
    })
    const { wrapper, state } = await render()
    expect(state.workRows[0]).toMatchObject({
      unit: 'M',
      inspectionResult: '',
      qualifiedQuantity: 0,
    })
    expect(button(wrapper, '提交检验').attributes('disabled')).toBeDefined()
  })
})
