vi.mock('element-plus/theme-chalk/base.css', () => ({}))
vi.mock('element-plus/es/components/dialog/style/css', () => ({}))
vi.mock('element-plus/es/components/button/style/css', () => ({}))
vi.mock('element-plus/es/components/checkbox/style/css', () => ({}))
vi.mock('element-plus/es/components/checkbox-group/style/css', () => ({}))
vi.mock('element-plus/es/components/alert/style/css', () => ({}))
vi.mock('element-plus/es/components/tag/style/css', () => ({}))
vi.mock('element-plus/es/components/table/style/css', () => ({}))
vi.mock('element-plus/es/components/table-column/style/css', () => ({}))
vi.mock('element-plus/es/components/scrollbar/style/css', () => ({}))
vi.mock('element-plus/es/components/icon/style/css', () => ({}))
vi.mock('element-plus/es/components/message/style/css', () => ({}))
vi.mock('element-plus/es/components/overlay/style/css', () => ({}))

import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import SubmitProductionDialog from '../SubmitProductionDialog.vue'
import { orderStatusApi } from '@/api/sales/orderStatus'

const api = vi.hoisted(() => ({
  precheckSubmitProduction: vi.fn(),
  submitProduction: vi.fn(),
}))
vi.mock('@/api/sales/orderStatus', () => ({ orderStatusApi: api }))

class ResizeObserverStub {
  observe() {}
  unobserve() {}
  disconnect() {}
}
vi.stubGlobal('ResizeObserver', ResizeObserverStub)

const wrappers: any[] = []
beforeEach(() => {
  orderStatusApi.submitProduction.mockResolvedValue({
    data: { orderId: 9, orderNo: 'SO9', planCount: 1, alreadySubmitted: false },
  })
})
afterEach(() => {
  wrappers.splice(0).forEach((w) => w.unmount())
  document.body.innerHTML = ''
  vi.clearAllMocks()
})

const basePrecheck = (overrides: Record<string, any> = {}) => ({
  orderId: 9,
  orderNo: 'SO9',
  customerName: '客户甲',
  deliveryDate: '2026-12-20',
  totalQuantity: 10,
  blocked: false,
  requiresConfirmation: false,
  submitted: false,
  blockers: [
    { code: 'ORDER_STATUS', label: '订单状态', passed: true, message: '订单已确认' },
    { code: 'CUSTOMER_RECEIPT', label: '客户回签', passed: true, message: '客户回签已确认' },
    { code: 'WORK_SPEC_VERSION', label: '作业规范版本', passed: true, message: '已定版/已发布，将按当前已发布版本锁定' },
  ],
  warnings: [
    { code: 'BOM_ROUTING', label: 'BOM/工艺路线', passed: true, message: 'BOM/工艺路线均有效' },
    { code: 'FINISHED_STOCK', label: '成品可用性', passed: false, message: '成品现货不足，需生产' },
    { code: 'SEMI_AVAILABILITY', label: '半成品可用性', passed: true, message: '半成品可用性满足' },
    { code: 'MATERIAL_AVAILABILITY', label: '原料可用性', passed: false, message: '原料缺口：' + Array.from({ length: 12 }, (_, i) => `RM000${i}`).join('、') },
    { code: 'ORDER_KIT', label: '本单齐套', passed: false, message: '本单缺料 1 种物料' },
  ],
  issues: [],
  unverifiedCodes: [],
  resourcesVerified: true,
  resourceChecks: [
    { resourceType: 'SCREEN_PLATE', resourceName: '样式一', processName: '印刷', gap: 0, productCode: 'P-1' },
    { resourceType: 'FILM_COPY', resourceName: '样式一', processName: '印刷', gap: 0, coveredByScreen: true, productCode: 'P-1' },
  ],
  resourceWarnings: ['刀模 D1 仍在借'],
  ink: {
    verified: true,
    required: true,
    rows: [{ colorNo: 'RED', processName: '印刷', balanceGrams: 30, reservedGrams: 5, availableGrams: 25, availableBatchCount: 1 }],
  },
  ...overrides,
})

async function mountDialog() {
  const wrapper = mount(SubmitProductionDialog, {
    attachTo: document.body,
    props: { visible: true, orderId: 9 },
    global: { directives: { loading: () => {} } },
  })
  wrappers.push(wrapper)
  await flushPromises()
  await nextTick()
  return wrapper
}

function submitButton() {
  return Array.from(document.body.querySelectorAll('button')).find((b) =>
    b.textContent?.trim().includes('提交生产'),
  ) as HTMLButtonElement | undefined
}

describe('提交生产结构化弹窗', () => {
  it('展示订单摘要、提交条件、材料准备、工程资源与油墨准备', async () => {
    orderStatusApi.precheckSubmitProduction.mockResolvedValue({ data: basePrecheck() })
    await mountDialog()
    const text = document.body.textContent || ''
    expect(text).toContain('SO9')
    expect(text).toContain('客户甲')
    expect(text).toContain('交货日期')
    expect(text).toContain('订单数量')
    expect(text).toContain('提交条件')
    expect(text).toContain('订单状态')
    expect(text).toContain('客户回签')
    expect(text).toContain('作业规范版本')
    expect(text).toContain('材料准备')
    expect(text).toContain('BOM / 工艺路线')
    expect(text).toContain('成品')
    expect(text).toContain('半成品')
    expect(text).toContain('原料')
    expect(text).toContain('本单齐套')
    expect(text).toContain('工程资源')
    expect(text).toContain('样式一')
    expect(text).toContain('刀模')
    expect(text).toContain('油墨准备')
    expect(text).toContain('RED')
    expect(text).toContain('有可用墨，数量待确认')
    expect(text).toContain('可以提交生产')
    expect(submitButton()?.disabled).toBe(false)
  })

  it('规范版本未定版/未发布时展示阻断且提交按钮禁用，无油墨数据时不显示油墨区', async () => {
    orderStatusApi.precheckSubmitProduction.mockResolvedValue({
      data: basePrecheck({
        blocked: true,
        resourcesVerified: false,
        resourceChecks: [],
        resourceWarnings: [],
        ink: undefined,
        blockers: [
          { code: 'ORDER_STATUS', label: '订单状态', passed: true, message: '订单已确认' },
          { code: 'CUSTOMER_RECEIPT', label: '客户回签', passed: true, message: '客户回签已确认' },
          {
            code: 'WORK_SPEC_VERSION',
            label: '作业规范版本',
            passed: false,
            message: '产品[P-1] 尚未制定作业规范，请先在产品作业规范页制定并发布；请先定版/发布后再提交生产',
          },
        ],
      }),
    })
    await mountDialog()
    const text = document.body.textContent || ''
    expect(text).toContain('暂不能提交')
    expect(text).toContain('尚未制定作业规范')
    expect(text).not.toContain('油墨准备')
    expect(submitButton()?.disabled).toBe(true)
    expect(orderStatusApi.submitProduction).not.toHaveBeenCalled()
  })

  it('存在未发布草稿时在页面内显示已发布/草稿并勾选确认后提交 confirmVersion=true', async () => {
    const message =
      '产品[P-1] 存在更新的未发布规范版本 V2.0（草稿），按最新已发布版本 V1.0 排产需确认'
    orderStatusApi.precheckSubmitProduction.mockResolvedValue({
      data: basePrecheck({
        requiresConfirmation: true,
        issues: [
          {
            kind: 'UNPUBLISHED_NEWER',
            productId: 1,
            productCode: 'P-1',
            latestVersionNo: 'V1.0',
            unpublishedVersionNo: 'V2.0',
            unpublishedStatus: 'DRAFT',
            message,
          },
        ],
        blockers: [
          { code: 'ORDER_STATUS', label: '订单状态', passed: true, message: '订单已确认' },
          { code: 'CUSTOMER_RECEIPT', label: '客户回签', passed: true, message: '客户回签已确认' },
          { code: 'WORK_SPEC_VERSION', label: '作业规范版本', passed: true, requiresConfirmation: true, message },
        ],
      }),
    })
    await mountDialog()
    const text = document.body.textContent || ''
    expect(text).toContain('规范版本需核对')
    expect(text).toContain('已发布：V1.0')
    expect(text).toContain('草稿：V2.0（未发布）')
    expect(submitButton()?.disabled).toBe(true)

    const checkbox = document.body.querySelector('input[type="checkbox"]') as HTMLInputElement | null
    expect(checkbox).toBeTruthy()
    checkbox!.checked = true
    checkbox!.dispatchEvent(new Event('change', { bubbles: true }))
    await nextTick()
    await flushPromises()
    expect(submitButton()?.disabled).toBe(false)
    submitButton()!.click()
    await flushPromises()
    expect(orderStatusApi.submitProduction).toHaveBeenCalledWith(9, true)
  })
})
