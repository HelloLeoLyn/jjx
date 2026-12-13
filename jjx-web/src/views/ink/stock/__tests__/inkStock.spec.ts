import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, shallowMount } from '@vue/test-utils'
import Panel from '../components/InkStockPanel.vue'

const mocks = vi.hoisted(() => ({
  summary: vi.fn(),
  batches: vi.fn(),
  list: vi.fn(),
  reconcile: vi.fn(),
  adjust: vi.fn(),
  reverse: vi.fn(),
  prompt: vi.fn(),
  warning: vi.fn(),
  success: vi.fn(),
  error: vi.fn(),
}))
vi.mock('@/api/engineering/inkLedger', () => ({ inkLedgerApi: mocks }))
vi.mock('element-plus', async (original) => ({
  ...(await original<typeof import('element-plus')>()),
  ElMessage: mocks,
  ElMessageBox: { prompt: mocks.prompt },
}))

const summaryRow = {
  colorNo: 'C1',
  batchCount: 2,
  inGrams: 6,
  outGrams: 2,
  adjustGrams: -1,
  balanceGrams: 3,
}
const batchRow = {
  batchId: 7,
  batchNo: 'INK-2612-0007',
  tankNo: 'T1',
  colorNo: 'C1',
  status: 'AVAILABLE',
  revision: 4,
  remainingGrams: 2,
  inGrams: 3,
  outGrams: 1,
  adjustGrams: 0,
  balanceGrams: 2,
}
const ledgerRow = {
  ledgerId: 11,
  batchId: 7,
  batchNo: 'INK-2612-0007',
  tankNo: 'T1',
  colorNo: 'C1',
  direction: -1,
  transactionType: 'OUT',
  grams: 1,
  operatorName: '张三',
  occurredAt: '2026-12-13 10:00:00',
  requestId: 'REQ-1',
  remark: '工单领用',
}
const wrappers: ReturnType<typeof shallowMount>[] = []
function render() {
  const w = shallowMount(Panel, {
    global: {
      renderStubDefaultSlot: true,
      directives: { loading: () => {}, hasPermi: () => {} },
      stubs: {
        AppDialog: { template: '<section><slot/><slot name="footer"/></section>' },
        ElTableColumn: { template: '<span />' },
      },
    },
  })
  wrappers.push(w)
  return w
}
const state = (w: ReturnType<typeof shallowMount>) => (w.vm as any).$.setupState
beforeEach(() => {
  vi.resetAllMocks()
  mocks.summary.mockResolvedValue({ data: [summaryRow] })
  mocks.batches.mockResolvedValue({ data: [batchRow] })
  mocks.list.mockResolvedValue({ data: { records: [ledgerRow], total: 1 } })
  mocks.reconcile.mockResolvedValue({ data: [] })
  mocks.adjust.mockResolvedValue({ data: {} })
  mocks.reverse.mockResolvedValue({ data: {} })
  mocks.prompt.mockResolvedValue({ value: '原流水录错' })
})
afterEach(() => wrappers.splice(0).forEach((w) => w.unmount()))

describe('油墨色号账与流水', () => {
  it('色号汇总展示收发结存，下钻按色号加载罐与流水', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    expect(mocks.summary).toHaveBeenCalledWith(undefined)
    expect(s.rows).toEqual([summaryRow])
    await s.selectColor(summaryRow)
    expect(mocks.batches).toHaveBeenCalledWith('C1')
    expect(mocks.list).toHaveBeenCalledWith({ colorNo: 'C1', pageNum: 1, pageSize: 20 })
    expect(s.selectedColor).toBe('C1')
    expect(s.batches).toEqual([batchRow])
    expect(s.ledger).toEqual([ledgerRow])
    expect(s.ledgerTotal).toBe(1)
  })

  it('盘点提交批次版本、实数与原因，差异即时展示', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    await s.selectColor(summaryRow)
    s.openAdjust(batchRow)
    expect(s.adjustForm.targetGrams).toBe(2)
    s.adjustForm.targetGrams = 5
    expect(s.adjustDelta).toBe(3)
    s.adjustForm.reason = '盘盈实称'
    await s.submitAdjust()
    expect(mocks.adjust).toHaveBeenCalledWith({
      batchId: 7,
      targetGrams: 5,
      expectedRevision: 4,
      reason: '盘盈实称',
    })
    expect(mocks.success).toHaveBeenCalled()
    // 保存后重新拉汇总/罐/流水，结存以流水重算为准
    expect(mocks.summary.mock.calls.length).toBeGreaterThan(1)
    expect(mocks.batches.mock.calls.length).toBeGreaterThan(1)
  })

  it('盘点原因必填，空原因不提交', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    s.openAdjust(batchRow)
    s.adjustForm.targetGrams = 1
    await s.submitAdjust()
    expect(mocks.adjust).not.toHaveBeenCalled()
    expect(mocks.warning).toHaveBeenCalled()
  })

  it('红冲要求填写原因并写入反向流水；作废流水不可红冲', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    await s.reverse(ledgerRow)
    expect(mocks.prompt).toHaveBeenCalled()
    expect(mocks.reverse).toHaveBeenCalledWith(11, '原流水录错')
    mocks.reverse.mockClear()
    await s.reverse({ ...ledgerRow, ledgerId: 12, transactionType: 'WRITE_OFF' })
    expect(mocks.reverse).not.toHaveBeenCalled()
    mocks.prompt.mockRejectedValueOnce('cancel')
    await s.reverse({ ...ledgerRow, ledgerId: 13 })
    expect(mocks.reverse).not.toHaveBeenCalled()
    expect(mocks.error).not.toHaveBeenCalled()
  })

  it('核对账本：一致时给成功提示，有差异时报出罐数', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    await s.checkLedger()
    expect(s.reconcileDiff).toBe(0)
    expect(mocks.success).toHaveBeenCalled()
    mocks.reconcile.mockResolvedValueOnce({ data: [{ batchId: 7 }] })
    await s.checkLedger()
    expect(s.reconcileDiff).toBe(1)
    expect(mocks.warning).toHaveBeenCalled()
  })

  it('汇总按色号筛选，清空选择后不再展示下钻', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    await s.selectColor(summaryRow)
    s.keyword = 'C9'
    mocks.summary.mockResolvedValueOnce({ data: [{ ...summaryRow, colorNo: 'C9' }] })
    await s.loadSummary()
    expect(mocks.summary).toHaveBeenLastCalledWith('C9')
    expect(s.selectedColor).toBe('')
    expect(s.batches).toEqual([])
    expect(s.ledgerTotal).toBe(0)
  })
})
