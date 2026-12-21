import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, expect, it, vi } from 'vitest'
import Preview from '../ProductionStartPreview.vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { applyStartSkip, approveStartSkip, rejectStartSkip, previewStart, startSkipList } from '@/api/production/order'
vi.mock('@/api/production/order', () => ({ applyStartSkip: vi.fn(), approveStartSkip: vi.fn(), rejectStartSkip: vi.fn(), previewStart: vi.fn(), startSkipList: vi.fn().mockResolvedValue({ data: [] }) }))
const order = (id = '1') => ({ orderId: id, productCode: 'P1', productName: '产品一', plannedQuantity: 100, materialStatus: 1, workSpecVersionId: 5 }) as any
const response = (id = '1', blocked = false) => ({ data: { order: order(id), blocked, workSpecVersionNo: 'V3', conditions: [{ code: 'SPEC', label: '已发布规范', passed: !blocked, message: blocked ? '尚未发布' : '通过' }], warnings: ['缺网版，仅提醒'] } })
const wrappers: any[] = []
afterEach(() => { wrappers.splice(0).forEach(w => w.unmount()); vi.clearAllMocks(); vi.restoreAllMocks() })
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

function failedResponse() {
 const failed: any = response('1', true)
 failed.data.conditions = [
  { code: 'SCREEN', label: '网版', passed: false, message: '缺网版' },
  { code: 'DIE', label: '刀模', passed: false, message: '刀模在借' },
  { code: 'WORK_SPEC', label: '规范', passed: false, message: '规范未发布' },
 ]
 return failed
}
it('默认不勾，勾选与原因缺一不可；只为网版/刀模提交申请，不直接开工', async () => {
 vi.mocked(previewStart).mockResolvedValue(failedResponse())
 vi.mocked(startSkipList).mockResolvedValue({ data: [] } as any)
 vi.mocked(applyStartSkip).mockResolvedValue({ data: {} } as any)
 const warn = vi.spyOn(ElMessage, 'warning')
 const w = setup(); await flushPromises()
 const checks = w.findAll('input[type="checkbox"]'); expect(checks).toHaveLength(2)
 expect((checks[0].element as HTMLInputElement).checked).toBe(false)
 const submit = w.findAll('button').find(b => b.text() === '提交申请')!
 await submit.trigger('click'); await flushPromises(); expect(applyStartSkip).not.toHaveBeenCalled()
 expect(warn).toHaveBeenCalledWith('请先勾选申请跳过网版')
 await checks[0].setValue(true); await submit.trigger('click'); await flushPromises()
 expect(warn).toHaveBeenCalledWith('请填写跳过网版的原因')
 await w.findAll('textarea')[0].setValue(' 临时先行 ')
 await submit.trigger('click'); await flushPromises()
 expect(applyStartSkip).toHaveBeenCalledWith('1', { checkCode: 'SCREEN', reason: '临时先行' })
 expect(w.emitted('started')).toBeUndefined(); expect(w.emitted('ready')!.at(-1)).toEqual([false])
})
it('历史请求失败保持不可确认，换单后勾选和原因清空', async () => {
 vi.mocked(previewStart).mockResolvedValue(failedResponse())
 vi.mocked(startSkipList).mockResolvedValue({ data: [] } as any)
 const w = setup(); await flushPromises()
 await w.findAll('input[type="checkbox"]')[0].setValue(true)
 await w.findAll('textarea')[0].setValue('旧单原因')
 vi.mocked(previewStart).mockResolvedValue(response('2'))
 vi.mocked(startSkipList).mockRejectedValueOnce(new Error('审核记录读取失败'))
 await w.setProps({ order: order('2') }); await flushPromises()
 expect(w.emitted('ready')!.at(-1)).toEqual([false]); expect(w.text()).toContain('审核记录读取失败')
})
it('审核失败显示后端原因并保留待审；最后一项通过才发出已开工事件', async () => {
 vi.mocked(previewStart).mockResolvedValue(failedResponse())
 vi.mocked(startSkipList).mockResolvedValue({ data: [{ skipId: 9, orderId: 1, checkCode: 'SCREEN', status: 0, reason: '申请', applicantName: '甲' }] } as any)
 vi.spyOn(ElMessageBox, 'prompt').mockResolvedValue({ value: '同意', action: 'confirm' } as any)
 const error = vi.spyOn(ElMessage, 'error')
 vi.mocked(approveStartSkip).mockRejectedValueOnce(new Error('规范未发布，审核已回滚'))
 const w = setup(); await flushPromises()
 const approve = () => w.findAll('button').find(b => b.text() === '通过')!
 await approve().trigger('click'); await flushPromises()
 expect(error).toHaveBeenCalledWith('规范未发布，审核已回滚'); expect(w.text()).toContain('待审核')
 expect(w.emitted('started')).toBeUndefined()
 vi.mocked(approveStartSkip).mockResolvedValueOnce({ data: false } as any)
 await approve().trigger('click'); await flushPromises(); expect(w.emitted('started')).toBeUndefined()
 vi.mocked(approveStartSkip).mockResolvedValueOnce({ data: true } as any)
 await approve().trigger('click'); await flushPromises(); expect(w.emitted('started')).toHaveLength(1)
})
it('驳回保留旧记录，可重新申请并显示驳回原因', async () => {
 vi.mocked(previewStart).mockResolvedValue(failedResponse())
 vi.mocked(startSkipList).mockResolvedValue({ data: [{ skipId: 9, orderId: 1, checkCode: 'SCREEN', status: 2, reason: '旧申请', applicantName: '甲', approveRemark: '需完善' }] } as any)
 const w = setup(); await flushPromises()
 expect(w.text()).toContain('已驳回');expect(w.text()).toContain('需完善')
 expect(w.findAll('.skip-row').filter(r => r.isVisible())).toHaveLength(2)
})

it('已生成领料单失败时展示原因且不提供跳过勾选', async () => {
 const failed: any = response('1', true)
 failed.data.conditions = [
  { code: 'SCREEN', label: '网版', passed: false, message: '缺网版' },
  {
   code: 'PRODUCTION_PICK',
   label: '已生成领料单',
   passed: false,
   message: '尚未生成有效的生产领料单，请先生成领料单后再开工',
  },
 ]
 vi.mocked(previewStart).mockResolvedValueOnce(failed)
 vi.mocked(startSkipList).mockResolvedValueOnce({ data: [] } as any)
 const w = setup(); await flushPromises()
 expect(w.text()).toContain('已生成领料单')
 expect(w.text()).toContain('尚未生成有效的生产领料单')
 expect(w.text()).not.toContain('申请跳过已生成领料单')
 expect(w.findAll('input[type="checkbox"]')).toHaveLength(1)
 expect(w.emitted('ready')!.at(-1)).toEqual([false])
})
it('已生成领料单通过时允许确认且不出现跳过勾选', async () => {
 const passed: any = response('1', false)
 passed.data.conditions = [
  { code: 'PRODUCTION_PICK', label: '已生成领料单', passed: true, message: '通过' },
 ]
 vi.mocked(previewStart).mockResolvedValueOnce(passed)
 const w = setup(); await flushPromises()
 expect(w.text()).toContain('已生成领料单')
 expect(w.findAll('input[type="checkbox"]')).toHaveLength(0)
 expect(w.emitted('ready')!.at(-1)).toEqual([true])
})

it('油墨需求未有效处理时显示缺失色号与未覆盖克数且不提供跳过', async () => {
 const failed: any = response('1', true)
 failed.data.conditions = [
  { code: 'SCREEN', label: '网版', passed: false, message: '缺网版' },
  {
   code: 'PRODUCTION_INK',
   label: '油墨需求有效处理',
   passed: false,
   message: '油墨需求未有效处理：色号 RAL 3007 需求 100g，有效覆盖 60g，未覆盖 40g（调配 0g、领用 60g、预占 0g）',
  },
 ]
 vi.mocked(previewStart).mockResolvedValueOnce(failed)
 vi.mocked(startSkipList).mockResolvedValueOnce({ data: [] } as any)
 const w = setup(); await flushPromises()
 expect(w.text()).toContain('油墨需求有效处理')
 expect(w.text()).toContain('RAL 3007')
 expect(w.text()).toContain('未覆盖 40g')
 expect(w.text()).not.toContain('申请跳过油墨需求有效处理')
 expect(w.findAll('input[type="checkbox"]')).toHaveLength(1)
 expect(w.emitted('ready')!.at(-1)).toEqual([false])
})
