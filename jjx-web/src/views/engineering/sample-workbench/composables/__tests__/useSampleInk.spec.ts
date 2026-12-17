import { beforeEach, describe, expect, it, vi } from 'vitest'
import { ref } from 'vue'

const demandApi = vi.hoisted(() => ({
  sample: vi.fn(),
  create: vi.fn(),
  reserve: vi.fn(),
  close: vi.fn(),
  batches: vi.fn(),
}))
const usageApi = vi.hoisted(() => ({
  sampleList: vi.fn(),
  recordSample: vi.fn(),
  returnSample: vi.fn(),
}))
const messages = vi.hoisted(() => ({ success: vi.fn(), error: vi.fn(), warning: vi.fn() }))

vi.mock('@/api/engineering/inkDemand', () => ({ inkDemandApi: demandApi }))
vi.mock('@/api/engineering/inkUsage', () => ({ inkUsageApi: usageApi }))
vi.mock('@/utils/requestId', () => ({ newRequestId: () => 'req-test' }))
vi.mock('element-plus', () => ({ ElMessage: messages }))

import { inkColor, useSampleInk } from '../useSampleInk'

function setup() {
  demandApi.sample.mockResolvedValue({
    data: [
      {
        demandId: 9,
        demandNo: 'INK-DEMAND-2612-0009',
        sourceType: 'ENGINEERING_SAMPLE',
        sourceId: 11,
        sourceRoundNo: 1,
        sourceProcessId: 101,
        status: 'PARTIAL',
        lines: [
          { lineId: 88, colorNo: 'C2', demandGrams: 5, remainingGrams: 3, fulfilledGrams: 2 },
        ],
      },
    ],
  })
  usageApi.sampleList.mockResolvedValue({
    data: [
      {
        usageId: 5,
        usageKind: 'USE',
        demandLineId: 88,
        grams: 2,
        returnedGrams: 0.5,
        returnableGrams: 1.5,
      },
    ],
  })
  return useSampleInk({ orderId: ref(11), roundNo: ref(1) })
}

beforeEach(() => {
  vi.clearAllMocks()
  demandApi.sample.mockResolvedValue({ data: [] })
  usageApi.sampleList.mockResolvedValue({ data: [] })
  demandApi.create.mockResolvedValue({ data: {} })
  demandApi.reserve.mockResolvedValue({})
  demandApi.close.mockResolvedValue({})
  usageApi.recordSample.mockResolvedValue({ data: {} })
  usageApi.returnSample.mockResolvedValue({ data: {} })
})

describe('useSampleInk 打样油墨闭环', () => {
  it('按真实样品单+轮次读取需求与用墨，并按工序/色号定位当前需求行', async () => {
    const ink = setup()
    await ink.load()
    expect(demandApi.sample).toHaveBeenCalledWith({ sampleOrderId: 11, roundNo: 1 })
    expect(usageApi.sampleList).toHaveBeenCalledWith({ sampleOrderId: 11, roundNo: 1 })
    const found = ink.demandFor(101, ' c2 ')
    expect(found?.demand.demandId).toBe(9)
    expect(found?.line.lineId).toBe(88)
    expect(ink.useRowsFor(88)).toHaveLength(1)
    expect(ink.demandFor(102, 'C2')).toBeNull()
  })

  it('从印刷工序发起消耗需求时显式携带样品单/轮次/工序和归一色号', async () => {
    const ink = setup()
    await ink.createDemand({ processId: 101, colorNo: ' c2 ', grams: 5, remark: ' 打样 ' })
    expect(demandApi.create).toHaveBeenCalledWith(
      expect.objectContaining({
        sourceType: 'ENGINEERING_SAMPLE',
        sourceId: 11,
        sourceRoundNo: 1,
        sourceProcessId: 101,
        nature: 'CONSUME',
        remark: '打样',
        lines: [{ colorNo: 'C2', grams: 5 }],
      })
    )
    expect(messages.success).toHaveBeenCalled()
  })

  it('预占、记用墨、退回和关闭都走各自接口并刷新数据', async () => {
    const ink = setup()
    await ink.reserve(88, 3, 2)
    expect(demandApi.reserve).toHaveBeenCalledWith(88, {
      batchId: 3,
      grams: 2,
      requestId: 'req-test',
    })
    await ink.recordUsage({ processId: 101, lineId: 88, batchId: 3, grams: 2, remark: ' ' })
    expect(usageApi.recordSample).toHaveBeenCalledWith({
      requestId: 'req-test',
      sampleOrderId: 11,
      roundNo: 1,
      processId: 101,
      lineId: 88,
      batchId: 3,
      grams: 2,
      remark: '',
    })
    await ink.returnUsage(5, 1, '未用')
    expect(usageApi.returnSample).toHaveBeenCalledWith(5, {
      requestId: 'req-test',
      grams: 1,
      remark: '未用',
    })
    await ink.closeDemand(9, ' 轮次结束 ')
    expect(demandApi.close).toHaveBeenCalledWith(9, '轮次结束')
    expect(demandApi.sample).toHaveBeenCalledTimes(4)
  })

  it('色号与后端同口径归一，超退/接口失败给出错误提示且不抛给页面', async () => {
    expect(inkColor(' 123 c ')).toBe('123C')
    expect(inkColor('ral 5024')).toBe('RAL 5024')
    usageApi.returnSample.mockRejectedValue(new Error('退回量超过可退量'))
    const ink = setup()
    expect(await ink.returnUsage(5, 9, '超退')).toBe(false)
    expect(messages.error).toHaveBeenCalledWith('退回量超过可退量')
  })
})
