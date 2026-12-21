import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, expect, it, vi } from 'vitest'
import { ElMessage, ElMessageBox } from 'element-plus'
import Review from '../ProductionStartSkipReviewDialog.vue'
import { approveStartSkip, rejectStartSkip, startSkipList } from '@/api/production/order'
vi.mock('@/api/production/order', () => ({ approveStartSkip: vi.fn(), rejectStartSkip: vi.fn(), startSkipList: vi.fn() }))
const wrappers: any[] = []
afterEach(() => { wrappers.splice(0).forEach(w => w.unmount());vi.clearAllMocks();vi.restoreAllMocks() })
const rows = [{ skipId: 9, orderId: 1, checkCode: 'SCREEN', status: 0, reason: '缺版先行', applicantName: '张三', applyTime: '2026-12-21 10:00' }]
function setup(allow = true) {
 const w = mount(Review, { props: { modelValue: true, orderId: 1, orderNo: 'WO1' }, global: { stubs: { ElDialog: { template: '<section><slot /></section>' } }, directives: { loading: {}, hasPermi: { mounted(el) { if (!allow) el.remove() } } } } });wrappers.push(w);return w
}
it('审核显示申请资料，无审核权限不显示审批按钮', async () => {
 vi.mocked(startSkipList).mockResolvedValue({ data: rows } as any)
 const w = setup(false);await flushPromises()
 expect(w.text()).toContain('张三');expect(w.text()).toContain('缺版先行');expect(w.text()).toContain('2026-12-21 10:00')
 expect(w.findAll('button').some(b => ['通过', '驳回'].includes(b.text()))).toBe(false)
})
it('通过后仅已开工通知列表刷新，部分审核保持窗口；驳回送出意见', async () => {
 vi.mocked(startSkipList).mockResolvedValue({ data: rows } as any)
 vi.spyOn(ElMessageBox,'prompt').mockResolvedValue({ value: '需完善', action: 'confirm' } as any)
 vi.mocked(approveStartSkip).mockResolvedValueOnce({ data: false } as any).mockResolvedValueOnce({ data: true } as any)
 vi.mocked(rejectStartSkip).mockResolvedValue({ data: null } as any)
 const w = setup();await flushPromises()
 const button = (name: string) => w.findAll('button').find(b => b.text() === name)!
 await button('通过').trigger('click');await flushPromises();expect(w.emitted('started')).toBeUndefined()
 await button('通过').trigger('click');await flushPromises();expect(w.emitted('started')).toHaveLength(1)
 await button('驳回').trigger('click');await flushPromises();expect(rejectStartSkip).toHaveBeenCalledWith(9, '需完善')
})
it('审核失败显示具体原因，读取失败不冒充暂无申请，切换工单不显示旧数据', async () => {
 vi.mocked(startSkipList).mockResolvedValue({ data: rows } as any)
 vi.spyOn(ElMessageBox,'prompt').mockResolvedValue({ value: '', action: 'confirm' } as any)
 vi.mocked(approveStartSkip).mockRejectedValue(new Error('客户未回签，审核已回滚'))
 const error = vi.spyOn(ElMessage,'error')
 const w = setup();await flushPromises()
 await w.findAll('button').find(b => b.text() === '通过')!.trigger('click');await flushPromises()
 expect(error).toHaveBeenCalledWith('客户未回签，审核已回滚');expect(w.text()).toContain('待审核')
 vi.mocked(startSkipList).mockRejectedValue(new Error('加载失败'))
 await w.setProps({ orderId: 2 });await flushPromises()
 expect(w.text()).toContain('加载失败');expect(w.text()).not.toContain('缺版先行');expect(w.text()).not.toContain('暂无跳过申请')
})
