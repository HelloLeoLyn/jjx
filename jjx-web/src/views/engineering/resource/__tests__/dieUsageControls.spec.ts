import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, shallowMount } from '@vue/test-utils'
import ResourcePage from '../index.vue'
vi.mock('@/directives', () => ({ hasPermi: () => true, hasRole: () => true }))
import { DieActionEnum, DieStatusEnum, DieUsageStatusEnum } from '@/enums/engineering/resource'

const mocks = vi.hoisted(() => ({
  api: { dies: vi.fn(), frames: vi.fn(), dieUsages: vi.fn(), borrowDie: vi.fn(), returnDie: vi.fn(), dieAction: vi.fn(), maintenance: vi.fn() },
  attachments: { list: vi.fn(), upload: vi.fn() },
  message: { warning: vi.fn(), success: vi.fn(), error: vi.fn() },
}))
vi.mock('vue-router', async original => ({ ...(await original<typeof import('vue-router')>()), useRoute: () => ({ name: 'EngineeringDieResource' }) }))
vi.mock('@/utils/request', () => ({ default: {} }))
vi.mock('@/api/engineering/resource', () => ({ engineeringResourceApi: mocks.api }))
vi.mock('@/api/system/attachment', () => ({ attachmentApi: mocks.attachments }))
vi.mock('@/api/product', () => ({ searchProduct: vi.fn() }))
vi.mock('@/utils/format', () => ({ download: vi.fn() }))
vi.mock('element-plus', async original => ({ ...(await original<typeof import('element-plus')>()), ElMessage: mocks.message }))
const wrappers: ReturnType<typeof shallowMount>[] = []
const die = { die_id: 1, die_no: 'D1', status: DieStatusEnum.AVAILABLE.value, quantity: 3 }
function render() {
  const w = shallowMount(ResourcePage, { global: {
    renderStubDefaultSlot: true,
    directives: { hasPermi: () => {}, loading: () => {} },
    stubs: { ElAlert: { props: ['title'], template: '<p role="alert">{{ title }}</p>' }, ElCard: { template: '<section><slot name="header"/><slot/></section>' }, ElTable: { props: ['data'], template: '<div><slot/></div>' }, ElTableColumn: { template: '<span />' },
      ElDialog: { props: ['modelValue'], template: '<aside v-if="modelValue"><slot/><slot name="footer"/></aside>' },
      ElDrawer: { props: ['modelValue'], template: '<aside v-if="modelValue"><slot/></aside>' }, Pagination: true, TableActionColumn: true },
  } })
  wrappers.push(w); return w
}
const state = (w: ReturnType<typeof shallowMount>) => (w.vm as any).$.setupState
beforeEach(() => {
  vi.clearAllMocks()
  vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] })
  vi.setSystemTime(new Date('2026-12-03T10:00:00+08:00'))
  mocks.api.dies.mockResolvedValue({ data: { records: [die], total: 1 } })
  mocks.api.dieUsages.mockReset().mockResolvedValue({ data: [] })
  mocks.api.dieAction.mockReset().mockResolvedValue({ data: 1 })
  mocks.api.maintenance.mockResolvedValue({ data: [] })
  mocks.attachments.list.mockResolvedValue({ data: [] })
  mocks.attachments.upload.mockResolvedValue({ data: { id: 1 } })
})
afterEach(() => { wrappers.splice(0).forEach(w => w.unmount()); vi.useRealTimers() })

describe('刀模在借管控与借还页面', () => {
  it('点击维护先核验在借并提示借用人/预计归还；归还后可打开原维护弹窗', async () => {
    const w = render(); await flushPromises(); const s = state(w)
    mocks.api.dieUsages.mockResolvedValueOnce({ data: [{ status: DieUsageStatusEnum.BORROWED.value, return_time: null, borrower: '借用甲', due_date: '2026-12-05' }] })
    await s.openAction(die)
    expect(s.actionVisible).toBe(false)
    expect(mocks.message.warning).toHaveBeenCalledWith(expect.stringContaining('借用甲，预计归还：2026-12-05'))
    expect(mocks.api.dieAction).not.toHaveBeenCalled()
    await s.openAction(die)
    expect(s.actionVisible).toBe(true)
    expect(s.actionForm.actionType).toBe(DieActionEnum.REPAIR.value)
    expect(DieActionEnum.items.map(row => row.label)).not.toContain('领用')
    expect(DieActionEnum.items.map(row => row.label)).not.toContain('归还')
  })
  it('无法核验不开放维护；提交时后端因并发借出拒绝则保留弹窗并显示错误', async () => {
    const w = render(); await flushPromises(); const s = state(w)
    mocks.api.dieUsages.mockRejectedValueOnce(new Error('查询失败'))
    await s.openAction(die); expect(s.actionVisible).toBe(false)
    expect(mocks.message.error).toHaveBeenCalledWith('查询失败')
    await s.openAction(die)
    mocks.api.dieAction.mockRejectedValueOnce(new Error('刀模仍在借；借用人：借用乙'))
    await s.saveAction()
    expect(s.actionVisible).toBe(true); expect(s.actionSaving).toBe(false)
    expect(mocks.message.error).toHaveBeenCalledWith(expect.stringContaining('仍在借'))
  })
  it('11MB前端直接拒绝不请求，10MB边界沿用原上传来源与分类', async () => {
    const w = render(); await flushPromises(); const s = state(w)
    s.drawingDie = die
    await s.uploadDrawing({ file: { name: 'oversize.pdf', size: 11 * 1024 * 1024 } })
    expect(mocks.attachments.upload).not.toHaveBeenCalled()
    expect(mocks.message.warning).toHaveBeenCalledWith('单个文件不能超过 10MB')
    const file = { name: 'boundary.pdf', size: 10 * 1024 * 1024 }
    await s.uploadDrawing({ file })
    expect(mocks.attachments.upload).toHaveBeenCalledWith(file, 'engineering_die', 1, undefined, undefined, 'DIE_DRAWING')
  })
  it('预计归还已过且未归还才标逾期，筛选只保留逾期；日期跨天自动刷新', async () => {
    const w = render(); await flushPromises(); const s = state(w)
    const base = { status: DieUsageStatusEnum.BORROWED.value, return_time: null }
    const rows = [
      { ...base, usage_id: 1, due_date: '2026-12-02' },
      { ...base, usage_id: 2, due_date: '2026-12-03' },
      { ...base, usage_id: 3, due_date: null },
      { ...base, usage_id: 4, status: DieUsageStatusEnum.RETURNED.value, due_date: '2026-12-01', return_time: '2026-12-02' },
    ]
    mocks.api.dieUsages.mockResolvedValueOnce({ data: rows })
    await s.showUsages(die)
    expect(rows.map(s.isOverdue)).toEqual([true, false, false, false])
    s.onlyOverdue = true
    expect(s.filteredUsages.map((row: any) => row.usage_id)).toEqual([1])
    vi.setSystemTime(new Date('2026-12-04T10:00:00+08:00')); vi.advanceTimersByTime(60_000)
    expect(s.filteredUsages.map((row: any) => row.usage_id)).toEqual([1, 2])
    expect(w.text()).toContain('仅看逾期')
  })
  it('领用上限取已有刀模数量，超量/非整数不请求，数量3领1沿用接口', async () => {
    const w = render(); await flushPromises(); const s = state(w)
    s.openBorrow({ ...die, quantity: 1 }); s.borrowForm.borrower = '借用甲'; s.borrowForm.quantity = 2
    expect(s.borrowMaximum).toBe(1)
    await s.saveBorrow(); expect(mocks.api.borrowDie).not.toHaveBeenCalled()
    expect(mocks.message.warning).toHaveBeenCalledWith('领用把数不得超过刀模数量（1）')
    s.openBorrow(die); s.borrowForm.borrower = '借用甲'; s.borrowForm.quantity = 1.5
    await s.saveBorrow(); expect(mocks.api.borrowDie).not.toHaveBeenCalled()
    s.borrowForm.quantity = 1; mocks.api.borrowDie.mockResolvedValueOnce({ data: 7 })
    await s.saveBorrow()
    expect(mocks.api.borrowDie).toHaveBeenCalledWith(1, expect.objectContaining({ borrower: '借用甲', quantity: 1 }))
  })
  it('空数量提示未登记，保留原99把输入上限与领用规则，不补写刀模数量', async () => {
    const w = render(); await flushPromises(); const s = state(w)
    s.openBorrow({ ...die, quantity: null }); await flushPromises()
    expect(w.text()).toContain('数量未登记')
    expect(s.borrowMaximum).toBe(99)
    s.borrowForm.borrower = '借用甲'; s.borrowForm.quantity = 2
    mocks.api.borrowDie.mockResolvedValueOnce({ data: 8 })
    await s.saveBorrow()
    expect(mocks.api.borrowDie).toHaveBeenCalledWith(1, expect.objectContaining({ quantity: 2 }))
    expect(s.borrowDieRow.quantity).toBeNull()
    s.openBorrow({ ...die, quantity: 0 }); s.borrowForm.borrower = '借用甲'
    await s.saveBorrow()
    expect(mocks.api.borrowDie).toHaveBeenCalledTimes(1)
    expect(mocks.message.warning).toHaveBeenCalledWith('领用把数不得超过刀模数量（0）')
  })
  it('领用/归还维护履历显示中文动作，刀模状态仍展示可用', async () => {
    const w = render(); await flushPromises(); const s = state(w)
    mocks.api.maintenance.mockResolvedValueOnce({ data: [{ action_type: 'BORROW', before_status: 'AVAILABLE', after_status: 'AVAILABLE' }, { action_type: 'RETURN', before_status: 'AVAILABLE', after_status: 'AVAILABLE' }] })
    await s.showHistory('DIE', 1)
    expect(s.history.map((row: any) => s.maintenanceActionLabel(row.action_type))).toEqual(['领用', '归还'])
    expect(s.resourceStatusLabel(s.history[0].after_status)).toBe('可用')
    expect(s.maintenanceActionLabel('历史动作')).toBe('历史动作')
  })
})
