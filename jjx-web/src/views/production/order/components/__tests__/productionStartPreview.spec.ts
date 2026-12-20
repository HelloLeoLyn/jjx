import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, expect, it, vi } from 'vitest'
import Preview from '../ProductionStartPreview.vue'
import { previewStart, startSkipList } from '@/api/production/order'
vi.mock('@/api/production/order', () => ({ previewStart: vi.fn(), startSkipList: vi.fn().mockResolvedValue({ data: [] }) }))
const order = (id = '1') => ({ orderId: id, productCode: 'P1', productName: '产品一', plannedQuantity: 100, materialStatus: 1, workSpecVersionId: 5 }) as any
const response = (id = '1', blocked = false) => ({ data: { order: order(id), blocked, workSpecVersionNo: 'V3', conditions: [{ code: 'SPEC', label: '已发布规范', passed: !blocked, message: blocked ? '尚未发布' : '通过' }], warnings: ['缺网版，仅提醒'] } })
const wrappers: any[] = []
afterEach(() => { wrappers.splice(0).forEach(w => w.unmount()); vi.clearAllMocks() })
function setup() { const w = mount(Preview, { props: { order: order() }, global: { directives: { loading: {}, hasPermi: {} } } }); wrappers.push(w); return w }
it('展示摘要与资源提醒，阻断项来自后端，重新检查期间禁用确认', async () => {
 vi.mocked(previewStart).mockResolvedValue(response() as any)
 const w = setup(); expect(w.emitted('ready')!.at(-1)).toEqual([false]); await flushPromises()
 expect(w.text()).toContain('产品一'); expect(w.text()).toContain('V3'); expect(w.text()).toContain('不阻断开工'); expect(w.text()).toContain('领料尚未完成')
 expect(w.emitted('ready')!.at(-1)).toEqual([true])
 vi.mocked(previewStart).mockResolvedValue(response('1', true) as any)
 await w.find('button').trigger('click'); await flushPromises()
 expect(w.text()).toContain('尚未发布'); expect(w.emitted('ready')!.at(-1)).toEqual([false])
})
it('接口失败不允许确认；切换工单后迟到请求不能覆盖新单', async () => {
 let resolve!: (v:any) => void
 vi.mocked(previewStart).mockImplementationOnce(() => new Promise(done => { resolve = done }) as any).mockResolvedValueOnce(response('2') as any)
 const w = setup(); await w.setProps({ order: order('2') }); await flushPromises()
 expect(w.emitted('ready')!.at(-1)).toEqual([true])
 resolve(response('1', true)); await flushPromises()
 expect(w.emitted('ready')!.at(-1)).toEqual([true]); expect(w.text()).not.toContain('尚未发布')
 vi.mocked(previewStart).mockRejectedValueOnce(new Error('检查不可用'))
 await w.find('button').trigger('click'); await flushPromises()
 expect(w.emitted('ready')!.at(-1)).toEqual([false]); expect(w.text()).toContain('检查不可用')
})
it('预检缺少阻断判定时不允许确认', async () => {
 const malformed: any = response(); delete malformed.data.blocked
 vi.mocked(previewStart).mockResolvedValueOnce(malformed)
 const w = setup(); await flushPromises()
 expect(w.emitted('ready')!.at(-1)).toEqual([false]); expect(w.text()).toContain('开工检查结果不完整')
})
it('网版/刀模未通过时显示跳过申请与待审核记录', async () => {
 const failed: any = response('1', true)
 failed.data.conditions = [{ code: 'SCREEN', label: '网版', passed: false, message: '缺网版覆盖的样式 1 项' }]
 vi.mocked(previewStart).mockResolvedValueOnce(failed)
 vi.mocked(startSkipList).mockResolvedValueOnce({ data: [{ skipId: 9, checkCode: 'SCREEN', status: 0, reason: '缺版先开机', applicantName: '甲' }] } as any)
 const w = setup(); await flushPromises()
 expect(w.text()).toContain('申请跳过网版'); expect(w.text()).toContain('待审核'); expect(w.text()).toContain('缺版先开机')
})
