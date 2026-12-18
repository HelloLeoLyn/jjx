import { describe, expect, it, vi } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import Panel from '../PlanConversionChecks.vue'
import type { PlanConvertPrecheck } from '@/types/production/order'
vi.mock('element-plus/es/components/base/style/css', () => ({}))
vi.mock('element-plus/es/components/tag/style/css', () => ({}))
vi.mock('element-plus/es/components/table/style/css', () => ({}))
vi.mock('element-plus/es/components/table-column/style/css', () => ({}))
vi.mock('element-plus/es/components/scrollbar/style/css', () => ({}))
class ResizeObserverStub {
  observe() {}
  unobserve() {}
  disconnect() {}
}
vi.stubGlobal('ResizeObserver', ResizeObserverStub)
const data = (): PlanConvertPrecheck => ({
  planId: 1,
  planNo: 'P1',
  blocked: false,
  blockers: [
    { code: 'SPEC', label: '规范', passed: true, message: '已发布' },
    { code: 'RECEIPT', label: '回签', passed: false, message: '请先回签' },
  ],
  warnings: [
    { code: 'FINISHED_STOCK', label: '成品', passed: false, message: '需生产' },
    {
      code: 'MATERIAL_AVAILABILITY',
      label: '原料',
      passed: false,
      message: '缺口：' + Array.from({ length: 13 }, (_, i) => `RM00000${i}`).join('，'),
    },
  ],
  resourcesVerified: true,
  resourceChecks: [],
  resourceWarnings: [],
  ink: {
    verified: true,
    required: true,
    rows: [
      {
        colorNo: 'RAL 3007',
        availableGrams: 0,
        reservedGrams: 30,
        balanceGrams: 30,
        availableBatchCount: 0,
      },
      {
        colorNo: 'RAL 1036',
        availableGrams: 20,
        reservedGrams: 5,
        balanceGrams: 25,
        availableBatchCount: 1,
      },
    ],
  },
})
describe('计划转工单检查清单', () => {
  it('阻断置顶、材料长明细可展开，成品需生产使用普通提示', async () => {
    const value = data()
    value.blocked = true
    const wrapper = mount(Panel, { props: { data: value } })
    await flushPromises()
    expect(wrapper.text()).toContain('暂不能下达')
    expect(wrapper.findAll('.condition')[0].text()).toContain('回签')
    expect(wrapper.find('.condition.blocked').text()).toContain('请先回签')
    expect(wrapper.find('.check-details').exists()).toBe(true)
    expect(wrapper.find('.check-details').attributes('open')).toBeUndefined()
    expect(wrapper.text()).toContain('待填写')
    expect(wrapper.text()).toContain('缺可用油墨')
    expect(wrapper.text()).toContain('有可用墨，数量待确认')
    wrapper.unmount()
  })
  it('明确区分无需油墨和未核验，读取失败不显示可以转工单', () => {
    const value = data()
    value.ink = { verified: true, required: false, rows: [] }
    const wrapper = mount(Panel, { props: { data: value } })
    expect(wrapper.text()).toContain('本方案无需油墨')
    wrapper.unmount()
    const failed = mount(Panel, { props: { error: '读取失败' } })
    expect(failed.text()).toContain('未核验')
    expect(failed.text()).not.toContain('可以转工单')
    failed.unmount()
    value.ink = { verified: false, message: '冻结规范缺少色号', rows: [] }
    const unknown = mount(Panel, { props: { data: value } })
    expect(unknown.text()).toContain('冻结规范缺少色号')
    expect(unknown.text()).not.toContain('本方案无需油墨')
    unknown.unmount()
  })
  it('材料准备标题右侧用料计算触发入口，其他复用场景默认不显示', async () => {
    const wrapper = mount(Panel, { props: { data: data(), showMaterialCalculation: true } })
    const button = wrapper.find('.materials-heading button')
    expect(button.text()).toBe('用料计算')
    await button.trigger('click')
    expect(wrapper.emitted('material-calculation')).toHaveLength(1)
    await wrapper.setProps({ materialCalculationDisabled: true })
    expect(button.attributes('disabled')).toBeDefined()
    wrapper.unmount()
    const other = mount(Panel, { props: { data: data() } })
    expect(other.find('.materials-heading button').exists()).toBe(false)
    other.unmount()
  })

})
