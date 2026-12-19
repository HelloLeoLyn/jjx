import { afterEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import Table from '../components/IqcMaterialTable.vue'
import Actions from '@/components/common-ui/TableActionColumn/index.vue'
import {
  InboundOrderStatusEnum as Order,
  InspectionResultEnum as Result,
} from '@/enums/inventory/InboundEnum'
import { QualityReviewStatus as Review, InspectionResult } from '@/enums/quality/InspectionEnum'
vi.mock('@/directives', () => ({ hasPermi: () => true, hasRole: () => true }))
const wrappers: ReturnType<typeof mount>[] = []
const row = (extra = {}) => ({
  itemId: '1',
  materialCode: 'M1',
  materialName: '胶膜',
  quantity: 100,
  qualifiedQuantity: 100,
  rejectedQuantity: 0,
  inspectionResult: Result.PASS.value,
  reviewStatus: Review.DRAFT,
  inspectionItems: [{ checkItem: '外观', result: InspectionResult.PASS }],
  unit: 'M',
  ...extra,
})
async function render(items: any[], extra = {}) {
  const wrapper = mount(Table, {
    props: {
      rows: items,
      orderStatus: Order.PENDING.value,
      canEdit: (r: any) => r.reviewStatus === Review.DRAFT,
      rowClass: () => '',
      progress: () => 0,
      canJudge: true,
      canDispose: true,
      isCompleted: false,
      ...extra,
    },
    global: { plugins: [ElementPlus] },
  })
  wrappers.push(wrapper)
  await flushPromises()
  return wrapper
}
afterEach(() => {
  wrappers.splice(0).forEach((w) => w.unmount())
  document.body.innerHTML = ''
})
const action = (wrapper: ReturnType<typeof mount>, key: string, item: any) => {
  const config = wrapper
    .getComponent(Actions)
    .props('actions')!
    .find((x) => x.key === key)!
  return typeof config.visible === 'function'
    ? config.visible({ row: item, index: 0 })
    : config.visible !== false
}
describe('精简材料表保留流程与辅助入口', () => {
  it('主表六列展示名称编码和实际单位，不再固定写件或显示无意义处置零量', async () => {
    const wrapper = await render([row()])
    expect(wrapper.findAll('thead th').map((x) => x.text())).toEqual([
      '',
      '物料',
      '来料数量',
      '合格数量',
      '不良数量',
      '检验进度',
      '操作',
    ])
    expect(wrapper.text()).toContain('胶膜')
    expect(wrapper.text()).toContain('M1')
    expect(wrapper.text()).toContain('100 M')
    expect(wrapper.text()).not.toContain('已处置')
    expect(wrapper.getComponent(Actions).props('maxVisible')).toBe(1)
  })
  it('有检验批直接定位台账，无批历史行使用原录入弹窗', async () => {
    const item = row({ lotId: 8 })
    const wrapper = await render([item])
    await wrapper
      .findAll('button')
      .find((x) => x.text() === '检验录入')!
      .trigger('click')
    expect(wrapper.emitted('open-lot')?.[0]).toEqual([item])
    expect(wrapper.emitted('edit')).toBeUndefined()
    await wrapper.setProps({ rows: [row()] })
    await flushPromises()
    await wrapper
      .findAll('button')
      .find((x) => x.text() === '检验录入')!
      .trigger('click')
    expect(wrapper.emitted('edit')).toHaveLength(1)
  })
  it('待复核主动作是主管复核；打印/批号/质量与处置历史保留更多', async () => {
    const item = row({ lotId: 8, inspectionId: 8, reviewStatus: Review.PENDING })
    const wrapper = await render([item])
    expect(action(wrapper, 'edit', item)).toBe(false)
    expect(action(wrapper, 'review', item)).toBe(true)
    expect(wrapper.findAll('button').some((x) => x.text() === '主管复核')).toBe(true)
    for (const key of ['lot-entry', 'print', 'checks', 'history', 'disposition-history'])
      expect(action(wrapper, key, item)).toBe(true)
    await wrapper
      .findAll('button')
      .find((x) => x.text() === '主管复核')!
      .trigger('click')
    expect(wrapper.emitted('review')?.[0]).toEqual([item])
  })
  it('处置仍按已复核不良且有剩余量；只读/无权限没有写动作', async () => {
    const item = row({
      inspectionResult: Result.FAIL.value,
      reviewStatus: Review.APPROVED,
      remainingDispositionQuantity: 2,
    })
    const wrapper = await render([item])
    expect(action(wrapper, 'dispose', item)).toBe(true)
    expect(wrapper.text()).toContain('待处置 2 M')
    await wrapper.setProps({ canEdit: () => false, canJudge: false, canDispose: false })
    for (const key of ['edit', 'review', 'dispose']) expect(action(wrapper, key, item)).toBe(false)
    expect(action(wrapper, 'dispose', { ...item, remainingDispositionQuantity: 0 })).toBe(false)
  })
})
