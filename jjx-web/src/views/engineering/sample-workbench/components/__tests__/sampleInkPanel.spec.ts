import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'

const api = vi.hoisted(() => ({
  demandApi: {
    sample: vi.fn(),
    create: vi.fn(),
    reserve: vi.fn(),
    close: vi.fn(),
    batches: vi.fn(),
  },
  usageApi: {
    sampleList: vi.fn(),
    recordSample: vi.fn(),
    returnSample: vi.fn(),
  },
}))
const perms = vi.hoisted(() => new Set<string>())

vi.mock('@/api/engineering/inkDemand', () => ({ inkDemandApi: api.demandApi }))
vi.mock('@/api/engineering/inkUsage', () => ({ inkUsageApi: api.usageApi }))
vi.mock('@/store/modules/user', () => ({
  useUserStore: () => ({ hasPermission: (permission: string) => perms.has(permission) }),
}))
vi.mock('element-plus', async (importOriginal) => {
  const actual = await importOriginal<typeof import('element-plus')>()
  return {
    ...actual,
    ElMessage: { success: vi.fn(), error: vi.fn(), warning: vi.fn() },
    ElMessageBox: { prompt: vi.fn() },
  }
})

vi.mock('element-plus/es/components/base/style/css', () => ({}))
vi.mock('element-plus/es/components/alert/style/css', () => ({}))
vi.mock('element-plus/es/components/button/style/css', () => ({}))
vi.mock('element-plus/es/components/card/style/css', () => ({}))
vi.mock('element-plus/es/components/tag/style/css', () => ({}))
vi.mock('element-plus/es/components/empty/style/css', () => ({}))
vi.mock('element-plus/es/components/input/style/css', () => ({}))
vi.mock('element-plus/es/components/input-number/style/css', () => ({}))
vi.mock('element-plus/es/components/dialog/style/css', () => ({}))
vi.mock('element-plus/es/components/table/style/css', () => ({}))
vi.mock('element-plus/es/components/table-column/style/css', () => ({}))
vi.mock('element-plus/es/components/form/style/css', () => ({}))
vi.mock('element-plus/es/components/form-item/style/css', () => ({}))
vi.mock('element-plus/es/components/radio/style/css', () => ({}))
vi.mock('element-plus/es/components/loading/style/css', () => ({}))
vi.mock('element-plus/es/components/message/style/css', () => ({}))
vi.mock('element-plus/es/components/message-box/style/css', () => ({}))
vi.mock('element-plus/es/components/scrollbar/style/css', () => ({}))
vi.mock('element-plus/es/components/tooltip/style/css', () => ({}))

class ResizeObserverStub {
  observe() {}
  unobserve() {}
  disconnect() {}
}
vi.stubGlobal('ResizeObserver', ResizeObserverStub)
vi.stubGlobal(
  'matchMedia',
  vi.fn().mockReturnValue({
    matches: false,
    addListener: vi.fn(),
    removeListener: vi.fn(),
    addEventListener: vi.fn(),
    removeEventListener: vi.fn(),
  })
)

import SampleInkPanel from '../SampleInkPanel.vue'
import { SampleOrderStatusEnum } from '@/enums/sales'

function printRow(over: Record<string, any> = {}) {
  return {
    uid: 'row-1',
    processId: 101,
    printName: '丝印',
    category: 'PANEL',
    status: 0,
    printRequirements: JSON.stringify({ styles: [{ inkColor: 'C2' }] }),
    colorNo: '',
    ...over,
  }
}

function mountPanel(over: Record<string, any> = {}, printList = [printRow()]) {
  return mount(SampleInkPanel, {
    props: {
      orderId: 11,
      roundNo: 1,
      printList,
      sampleStatus: SampleOrderStatusEnum.ENGINEERING.value,
      readonly: false,
      ...over,
    },
    global: { directives: { loading: {} } },
  })
}

beforeEach(() => {
  vi.clearAllMocks()
  perms.clear()
  perms.add('ink:view')
  perms.add('ink:edit')
  api.demandApi.sample.mockResolvedValue({
    data: [
      {
        demandId: 9,
        demandNo: 'INK-DEMAND-2612-0009',
        sourceType: 'ENGINEERING_SAMPLE',
        sourceId: 11,
        sourceRoundNo: 1,
        sourceProcessId: 101,
        status: 'PARTIAL',
        lines: [{ lineId: 88, colorNo: 'C2', demandGrams: 5, remainingGrams: 3, fulfilledGrams: 2 }],
      },
    ],
  })
  api.usageApi.sampleList.mockResolvedValue({
    data: [
      {
        usageId: 5,
        usageKind: 'USE',
        demandLineId: 88,
        tankNo: 'T2',
        grams: 2,
        usedBy: 'tester',
        usedAt: '2026-12-17T10:00:00',
        returnedGrams: 0.5,
        returnableGrams: 1.5,
      },
    ],
  })
  api.demandApi.batches.mockResolvedValue({
    data: [
      {
        batchId: 3,
        tankNo: 'T2',
        remainingGrams: 98,
        balanceGrams: 98,
        reservedGrams: 0,
        freeGrams: 98,
        reservations: [],
      },
    ],
  })
})

describe('SampleInkPanel 打样油墨入口', () => {
  it('按真实样品单轮次展示印刷工序、需求与领用/退回记录，未发起需求提供人工填克数入口', async () => {
    const wrapper = mountPanel({}, [
      printRow(),
      printRow({ uid: 'row-2', processId: 102, printName: '移印', colorNo: 'C2', printRequirements: '{}' }),
    ])
    await flushPromises()
    expect(api.demandApi.sample).toHaveBeenCalledWith({ sampleOrderId: 11, roundNo: 1 })
    expect(api.usageApi.sampleList).toHaveBeenCalledWith({ sampleOrderId: 11, roundNo: 1 })
    const text = wrapper.text()
    expect(text).toContain('丝印')
    expect(text).toContain('INK-DEMAND-2612-0009')
    expect(text).toContain('需求 5g')
    expect(text).toContain('净消耗 2g')
    expect(text).toContain('已退回 0.5g')
    expect(text).toContain('已退回 0.5g')
    expect(text).toContain('领用 2g')
    expect(text).toContain('退回')
    expect(text).toContain('移印')
    expect(text).toContain('未发起油墨需求')
    expect(text).toContain('发起油墨需求')
    expect(text).toContain('记用墨')
    expect(text).toContain('预占罐')
    wrapper.unmount()
  })

  it('样品不在工程打样中或只读时隐藏写操作入口，仍可查看记录', async () => {
    const wrapper = mountPanel({ sampleStatus: SampleOrderStatusEnum.SAMPLE_READY.value })
    await flushPromises()
    const text = wrapper.text()
    expect(text).toContain('INK-DEMAND-2612-0009')
    expect(text).toContain('净消耗 2g')
    const buttons = wrapper.findAll('button').map((button) => button.text().trim())
    expect(buttons).not.toContain('记用墨')
    expect(buttons).not.toContain('预占罐')
    expect(buttons).not.toContain('发起油墨需求')
    expect(buttons).not.toContain('关闭需求')
    wrapper.unmount()
  })

  it('未设置色号/未保存工序不阻断执行，只提示不能发起油墨；无 ink:view 不读取数据', async () => {
    const wrapper = mountPanel({}, [
      printRow({ uid: 'no-color', processId: 103, printName: '烫印', colorNo: '', printRequirements: '{}' }),
      printRow({ uid: 'unsaved', processId: null, printName: '手填工序' }),
    ])
    await flushPromises()
    expect(wrapper.text()).toContain('该印刷工序未设置色号，不能发起油墨需求；不影响工序执行。')
    expect(wrapper.text()).toContain('请先在方案编制保存印刷工序，再发起油墨需求；无油墨使用不阻断工序执行。')
    expect(wrapper.findAll('button').map((button) => button.text().trim())).not.toContain('发起油墨需求')
    wrapper.unmount()

    perms.clear()
    vi.clearAllMocks()
    const closed = mountPanel()
    await flushPromises()
    expect(closed.text()).toContain('当前账号没有油墨查看权限')
    expect(api.demandApi.sample).not.toHaveBeenCalled()
    closed.unmount()
  })
})
