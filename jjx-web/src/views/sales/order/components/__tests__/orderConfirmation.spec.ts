import { beforeEach, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import OrderConfirmationPanel from '../OrderConfirmationPanel.vue'
import { orderConfirmationApi } from '@/api/sales/orderConfirmation'

vi.mock('@/api/sales/orderConfirmation', () => ({
  orderConfirmationApi: {
    summary: vi.fn(),
    submitCheck: vi.fn(),
    history: vi.fn(),
    decide: vi.fn(),
    approveWaiver: vi.fn(),
  },
}))
vi.mock('@/store/modules/user', () => ({
  useUserStore: () => ({ hasPermission: () => true }),
}))

const basis = (itemId: number) => ({
  orderId: 7,
  itemId,
  customerId: 1,
  productId: 100,
  specVersionId: 3,
  fingerprint: 'fp',
  customerVersion: 'A',
  changeDescription: '',
})

const line = (itemId: number, over: Record<string, unknown> = {}) => ({
  itemId,
  productCode: 'P001',
  productName: '产品A',
  assessment: {
    basis: basis(itemId),
    suggestion: 'REUSABLE',
    historyIds: [5],
    reasons: [],
  },
  record: null,
  flow: 'UNDECIDED',
  ...over,
})

const summary = (lines: unknown[], flow = 'UNDECIDED') => ({
  data: { orderId: 7, flow, lines },
})

async function render(mode: 'submit' | 'audit' = 'audit') {
  const wrapper = mount(OrderConfirmationPanel, { props: { orderId: 7, mode } })
  await flushPromises()
  return wrapper
}

beforeEach(() => vi.clearAllMocks())

it('审核面板逐明细展示系统建议，缺工程资料不阻断商务审核', async () => {
  vi.mocked(orderConfirmationApi.summary).mockResolvedValueOnce(
    summary([line(11), line(12, { assessment: { basis: basis(12), suggestion: 'FIRST_CONFIRMATION', historyIds: [], reasons: [] } })]) as any
  )
  const w = await render()
  expect(w.text()).toContain('可沿用历史')
  expect(w.text()).toContain('首次确认')
  expect(w.vm.canProceed).toBe(true)
  expect((w.vm as any).blockers).toHaveLength(0)
  expect(w.text()).toContain('待工程资料，不影响商务审核')
  w.unmount()
})

it('已有沿用结论但没有同指纹历史时清理草稿，保存时要求改选新出图', async () => {
  vi.mocked(orderConfirmationApi.summary).mockResolvedValueOnce(
    summary([
      line(11, {
        assessment: {
          basis: basis(11),
          suggestion: 'ENGINEERING_CHANGED',
          historyIds: [],
          reasons: ['没有相同工程指纹的有效确认基准'],
        },
        record: {
          id: 1,
          conclusion: 'REUSE_HISTORY',
          historyId: 5,
          reason: '',
          stage: 'IMAGE_READY',
          basis: basis(11),
          operator: '审核员',
          approver: null,
          approvalReason: null,
          operatedAt: '2026-12-21T15:53:00',
        },
        flow: 'UNDECIDED',
      }),
    ]) as any,
  )
  const w = await render()
  expect((w.vm as any).drafts[11].conclusion).toBeUndefined()
  expect((w.vm as any).drafts[11].historyId).toBeNull()
  expect(await w.vm.saveDecisions()).toBe(false)
  expect(orderConfirmationApi.decide).not.toHaveBeenCalled()
  w.unmount()
})

it('未选结论或无需确认未填原因时不写正式结论', async () => {
  vi.mocked(orderConfirmationApi.summary).mockResolvedValueOnce(summary([line(11)]) as any)
  const w = await render()
  expect(await w.vm.saveDecisions()).toBe(false)
  expect(orderConfirmationApi.decide).not.toHaveBeenCalled()

  ;(w.vm as any).drafts[11] = { conclusion: 'NO_CONFIRMATION', reason: '  ', historyId: null }
  expect(await w.vm.saveDecisions()).toBe(false)
  expect(orderConfirmationApi.decide).not.toHaveBeenCalled()
  w.unmount()
})

it('混合结论按明细保存，免确认未特批时仍阻止通过', async () => {
  const drawing = {
    id: 5,
    conclusion: 'NEW_DRAWING',
    historyId: null,
    reason: '',
    stage: 'DECIDED',
    basis: basis(11),
    operator: '审核员',
    approver: null,
    approvalReason: null,
    operatedAt: '2026-12-12T10:00:00',
  }
  vi.mocked(orderConfirmationApi.summary)
    .mockResolvedValueOnce(
      summary([line(11, { record: drawing, flow: 'WAITING_DRAWING' }), line(12)]) as any
    )
    .mockResolvedValueOnce(
      summary(
        [
          line(11, { record: drawing, flow: 'WAITING_DRAWING' }),
          line(12, {
            record: { ...drawing, id: 6, conclusion: 'NO_CONFIRMATION', reason: '客户书面免确认' },
            flow: 'WAITING_APPROVAL',
          }),
        ],
        'WAITING_APPROVAL'
      ) as any
    )
    .mockResolvedValueOnce(
      summary(
        [
          line(11, { record: drawing, flow: 'WAITING_DRAWING' }),
          line(12, {
            record: {
              ...drawing,
              id: 7,
              conclusion: 'NO_CONFIRMATION',
              approver: '批准人',
              reason: '客户书面免确认',
            },
            flow: 'READY',
          }),
        ],
        'WAITING_DRAWING'
      ) as any
    )
  vi.mocked(orderConfirmationApi.decide).mockResolvedValue({ data: {} } as any)
  const w = await render()
  // 11 已有结论且未变化，只保存 12 的新结论。
  ;(w.vm as any).drafts[12] = {
    conclusion: 'NO_CONFIRMATION',
    reason: '客户书面免确认',
    historyId: null,
  }
  expect(await w.vm.saveDecisions()).toBe(false)
  expect(orderConfirmationApi.decide).toHaveBeenCalledExactlyOnceWith(7, 12, {
    conclusion: 'NO_CONFIRMATION',
    customerVersion: 'A',
    changeDescription: '',
    historyId: null,
    reason: '客户书面免确认',
    expectedRecordId: 0,
  })
  expect(w.text()).toContain('无需确认结论尚未批准')
  await w.vm.refresh()
  expect(w.vm.canProceed).toBe(true)
  w.unmount()
})

it('同产品重复明细按 itemId 各自保存，不共享结论', async () => {
  vi.mocked(orderConfirmationApi.summary)
    .mockResolvedValueOnce(summary([line(11), line(12)]) as any)
    .mockResolvedValueOnce(
      summary([
        line(11, {
          record: { id: 1, conclusion: 'NEW_DRAWING', historyId: null, reason: '', basis: basis(11) },
          flow: 'WAITING_DRAWING',
        }),
        line(12, {
          record: { id: 2, conclusion: 'NEW_DRAWING', historyId: null, reason: '', basis: basis(12) },
          flow: 'WAITING_DRAWING',
        }),
      ]) as any
    )
  vi.mocked(orderConfirmationApi.decide).mockResolvedValue({ data: {} } as any)
  const w = await render()
  ;(w.vm as any).drafts[11] = { conclusion: 'NEW_DRAWING', reason: '', historyId: null }
  ;(w.vm as any).drafts[12] = { conclusion: 'NEW_DRAWING', reason: '', historyId: null }
  expect(await w.vm.saveDecisions()).toBe(true)
  expect(orderConfirmationApi.decide).toHaveBeenCalledTimes(2)
  expect(vi.mocked(orderConfirmationApi.decide).mock.calls.map((call) => call[1])).toEqual([11, 12])
  expect(vi.mocked(orderConfirmationApi.decide).mock.calls.every((call) => call[2].expectedRecordId === 0)).toBe(true)
  w.unmount()
})

it('提交模式直接使用后端的阻断项与可提交判定', async () => {
  vi.mocked(orderConfirmationApi.submitCheck).mockResolvedValueOnce({
    data: {
      canSubmit: false,
      blockers: ['P001 产品A（明细11）：订单明细未绑定有效的已发布作业规范版本'],
      items: [
        {
          itemId: 11,
          productCode: 'P001',
          productName: '产品A',
          suggestion: 'MANUAL_REVIEW',
          reasons: ['订单明细未绑定有效的已发布作业规范版本'],
          blocked: true,
        },
      ],
    },
  } as any)
  const w = await render('submit')
  expect(w.vm.canProceed).toBe(false)
  expect(w.text()).toContain('确认关键字段不完整，不能提交审核')
  expect(w.text()).toContain('待人工判断')
  w.unmount()
})
