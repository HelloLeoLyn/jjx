import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { computed, defineComponent, h, inject, provide, type ComputedRef } from 'vue'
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
  samples: vi.fn(),
}))
vi.mock('@/api/engineering/inkLedger', () => ({ inkLedgerApi: mocks }))
vi.mock('@/api/engineering/colorSample', () => ({ colorSampleApi: { list: mocks.samples } }))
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

// 真实渲染列插槽，但不依赖 Element 表格布局，便于断言行内文本/按钮可见性。
const TableStub = defineComponent({
  name: 'ElTable',
  props: ['data'],
  setup(props, { slots }) {
    provide(
      'inkTableRows',
      computed(() => (props.data || []) as Record<string, any>[])
    )
    return () =>
      h(
        'div',
        { class: 'table-stub' },
        (props.data || []).length ? slots.default?.() : slots.empty?.()
      )
  },
})
const ColumnStub = defineComponent({
  name: 'ElTableColumn',
  props: ['label', 'prop', 'align'],
  setup(props, { slots }) {
    const rows = inject<ComputedRef<Record<string, any>[]>>(
      'inkTableRows',
      computed(() => [])
    )
    return () =>
      h(
        'div',
        {
          class: 'column-stub',
          'data-label': props.label,
          'data-align': props.align,
        },
        rows.value.map((row, index) =>
          h(
            'div',
            { class: 'cell', key: index },
            slots.default ? slots.default({ row }) : String(row[props.prop as string] ?? '')
          )
        )
      )
  },
})

const wrappers: ReturnType<typeof shallowMount>[] = []
function render() {
  const w = shallowMount(Panel, {
    global: {
      renderStubDefaultSlot: true,
      directives: { loading: () => {}, hasPermi: () => {} },
      stubs: {
        AppDialog: { template: '<section><slot/><slot name="footer"/></section>' },
        ElCard: { template: '<section><slot name="header"/><slot/></section>' },
        ElTable: TableStub,
        ElTableColumn: ColumnStub,
        ElTabs: {
          name: 'ElTabs',
          props: ['modelValue'],
          template: '<div class="tabs-stub"><slot /></div>',
        },
        ElTabPane: {
          name: 'ElTabPane',
          props: ['label', 'name'],
          template:
            '<section class="tab-pane-stub" :data-name="name"><h4>{{ label }}</h4><slot /></section>',
        },
        ElEmpty: {
          name: 'ElEmpty',
          props: ['description'],
          template: '<p class="empty-stub">{{ description }}</p>',
        },
        ElAlert: {
          name: 'ElAlert',
          props: ['title'],
          template: '<p class="alert-stub">{{ title }}</p>',
        },
      },
    },
  })
  wrappers.push(w)
  return w
}
const state = (w: ReturnType<typeof shallowMount>) => (w.vm as any).$.setupState
function columnCells(scope: any, label: string) {
  return scope.findAll(`.column-stub[data-label="${label}"] .cell`)
}
beforeEach(() => {
  vi.resetAllMocks()
  mocks.summary.mockResolvedValue({ data: [summaryRow] })
  mocks.batches.mockResolvedValue({ data: [batchRow] })
  mocks.list.mockResolvedValue({ data: { records: [ledgerRow], total: 1 } })
  mocks.reconcile.mockResolvedValue({ data: [] })
  mocks.adjust.mockResolvedValue({ data: {} })
  mocks.reverse.mockResolvedValue({ data: {} })
  mocks.prompt.mockResolvedValue({ value: '原流水录错' })
  mocks.samples.mockResolvedValue({ data: [] })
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
    await flushPromises()
    expect(mocks.batches).toHaveBeenCalledWith('C1')
    expect(mocks.list).toHaveBeenCalledWith({ colorNo: 'C1', pageNum: 1, pageSize: 20 })
    expect(s.selectedColor).toBe('C1')
    expect(s.batches).toEqual([batchRow])
    expect(s.ledger).toEqual([ledgerRow])
    expect(s.ledgerTotal).toBe(1)
    expect(w.findAllComponents({ name: 'ElTabPane' }).map((pane) => pane.props('label'))).toEqual([
      '罐/位置',
      '流水明细',
    ])
  })

  it('顶部统计卡汇总色号/罐数/结存与对账状态', async () => {
    const first = {
      ...summaryRow,
      colorNo: 'C1',
      batchCount: 2,
      inGrams: 1234.5,
      balanceGrams: 1029.5,
    }
    const second = {
      ...summaryRow,
      colorNo: 'C2',
      batchCount: 1,
      inGrams: 10,
      outGrams: 0,
      adjustGrams: 0,
      balanceGrams: 10,
    }
    mocks.summary.mockResolvedValue({ data: [first, second] })
    const w = render()
    await flushPromises()
    const s = state(w)
    expect(s.stats).toMatchObject({ colorCount: 2, batchCount: 3 })
    expect(s.stats.balanceGrams).toBe(1039.5)
    expect(s.reconcileLabel).toBe('未核对')
    expect(w.text()).toContain('1,039.500')
    expect(w.text()).toContain('1,234.500')
    expect(w.text()).toContain('未核对')
    mocks.reconcile.mockResolvedValueOnce({ data: [{ batchId: 7 }, { batchId: 8 }] })
    await s.checkLedger()
    await flushPromises()
    expect(s.reconcileLabel).toBe('不一致 2 罐')
    expect(w.text()).toContain('不一致 2 罐')
  })

  it('色号表显示有效参考色卡色块，空/非法色值不显示且色卡只取一次', async () => {
    mocks.summary.mockResolvedValue({
      data: [
        { ...summaryRow, colorNo: 'C1' },
        { ...summaryRow, colorNo: 'C2', batchCount: 1 },
        { ...summaryRow, colorNo: 'C3', batchCount: 1 },
      ],
    })
    mocks.samples.mockResolvedValue({
      data: [
        { code: 'C1', hex: '#c8102e' },
        { code: 'C1', hex: '#c8102e' },
        { code: 'C2', hex: 'not-a-color' },
        { code: 'C3', hex: null },
      ],
    })
    const w = render()
    await flushPromises()
    const s = state(w)
    expect(mocks.samples).toHaveBeenCalledTimes(1)
    expect(mocks.samples).toHaveBeenCalledWith({ limit: 500 })
    expect(s.colorHex('C1')).toBe('#C8102E')
    expect(s.colorHex('C2')).toBe('')
    expect(s.colorHex('C3')).toBe('')
    const swatches = w.findAll('.color-swatch')
    expect(swatches).toHaveLength(1)
    expect((swatches[0].element as HTMLElement).style.backgroundColor).toBeTruthy()
  })

  it('参考色卡请求失败不影响色号表渲染与下钻', async () => {
    mocks.samples.mockRejectedValueOnce(new Error('offline'))
    const w = render()
    await flushPromises()
    const s = state(w)
    expect(s.rows).toEqual([summaryRow])
    expect(s.error).toBe('')
    expect(w.text()).toContain('C1')
    expect(w.findAll('.color-swatch')).toHaveLength(0)
    await s.selectColor(summaryRow)
    await flushPromises()
    expect(s.batches).toEqual([batchRow])
    expect(s.ledger).toEqual([ledgerRow])
  })

  it('下钻页签切换不重新请求且保留分页状态', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    await s.selectColor(summaryRow)
    await flushPromises()
    expect(s.activeTab).toBe('batches')
    s.ledgerPage = 2
    s.activeTab = 'ledger'
    await flushPromises()
    expect(w.findComponent({ name: 'ElTabs' }).props('modelValue')).toBe('ledger')
    expect(mocks.batches).toHaveBeenCalledTimes(1)
    expect(mocks.list).toHaveBeenCalledTimes(1)
    s.activeTab = 'batches'
    await flushPromises()
    expect(s.ledgerPage).toBe(2)
    expect(mocks.list).toHaveBeenCalledTimes(1)
  })

  it('批次与流水位置显示小格号，整格不显示“号格”', async () => {
    mocks.batches.mockResolvedValue({
      data: [
        { ...batchRow, batchId: 7, batchNo: 'B-SLOT', tankNo: 'T1', slotNo: 2 },
        { ...batchRow, batchId: 8, batchNo: 'B-WHOLE', tankNo: 'T2', slotNo: null },
      ],
    })
    mocks.list.mockResolvedValue({
      data: {
        records: [
          { ...ledgerRow, ledgerId: 11, tankNo: 'T1', slotNo: 5 },
          { ...ledgerRow, ledgerId: 12, tankNo: 'T2', slotNo: null },
        ],
        total: 2,
      },
    })
    const w = render()
    await flushPromises()
    const s = state(w)
    await s.selectColor(summaryRow)
    await flushPromises()
    const batchPane = w.find('.tab-pane-stub[data-name="batches"]')
    expect(columnCells(batchPane, '位置').map((cell) => cell.text())).toEqual(['T1 · 2号格', 'T2'])
    const ledgerPane = w.find('.tab-pane-stub[data-name="ledger"]')
    const ledgerPositions = columnCells(ledgerPane, '位置')
    expect(ledgerPositions.map((cell) => cell.text())).toEqual(['T1 · 5号格', 'T2'])
    expect(ledgerPositions[1].text()).not.toContain('号格')
  })

  it('红冲按钮只对可红冲流水显示，红冲/作废不显示', async () => {
    mocks.list.mockResolvedValue({
      data: {
        records: [
          { ...ledgerRow, ledgerId: 11, transactionType: 'OUT' },
          { ...ledgerRow, ledgerId: 12, transactionType: 'REVERSE' },
          { ...ledgerRow, ledgerId: 13, transactionType: 'WRITE_OFF' },
        ],
        total: 3,
      },
    })
    const w = render()
    await flushPromises()
    const s = state(w)
    await s.selectColor(summaryRow)
    await flushPromises()
    const ledgerPane = w.find('.tab-pane-stub[data-name="ledger"]')
    const actions = columnCells(ledgerPane, '操作')
    expect(actions[0].find('el-button-stub').exists()).toBe(true)
    expect(actions[0].text()).toContain('红冲')
    expect(actions[1].find('el-button-stub').exists()).toBe(false)
    expect(actions[2].find('el-button-stub').exists()).toBe(false)
  })

  it('流水类型标签统一用领域枚举配色', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    expect(s.typeTag('IN')).toBe('success')
    expect(s.typeTag('OUT')).toBe('warning')
    expect(s.typeTag('WRITE_OFF')).toBe('danger')
    expect(s.typeTag('REVERSE')).toBe('info')
    expect(s.typeTag('ADJUST')).toBe('primary')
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

  it('空列表使用空状态，不请求色卡', async () => {
    mocks.summary.mockResolvedValue({ data: [] })
    const w = render()
    await flushPromises()
    const s = state(w)
    expect(s.stats).toMatchObject({ colorCount: 0, batchCount: 0, balanceGrams: 0 })
    expect(mocks.samples).not.toHaveBeenCalled()
    expect(w.findAll('.empty-stub').map((item) => item.text())).toContain('暂无油墨流水')
  })
})
