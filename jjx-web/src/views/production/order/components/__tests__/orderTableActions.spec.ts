import { beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import { mount } from '@vue/test-utils'
import OrderTableActions from '../OrderTableActions.vue'

const permission = vi.hoisted(() => ({ inkEdit: true }))
vi.mock('@/directives', () => ({
  hasPermi: (values: string[] | string) => {
    const list = Array.isArray(values) ? values : [values]
    return list.includes('ink:edit') ? permission.inkEdit : true
  },
}))
vi.mock('@/components/OperationPreviewDialog/registry', () => ({
  getOperation: (key: string) => ({ key }),
}))

const SlotStub = (name: string) =>
  defineComponent({
    name,
    setup(_, { slots }) {
      return () => h('div', [slots.default?.(), slots.dropdown?.()])
    },
  })

const ButtonStub = defineComponent({
  name: 'ElButton',
  props: { disabled: Boolean },
  setup(props, { slots }) {
    return () => h('button', { disabled: props.disabled }, slots.default?.())
  },
})

const DropdownItemStub = defineComponent({
  name: 'ElDropdownItem',
  props: { disabled: Boolean, command: String },
  setup(props, { slots }) {
    return () =>
      h(
        'div',
        {
          class: ['el-dropdown-menu__item', props.disabled ? 'is-disabled' : ''],
          'data-command': props.command,
        },
        slots.default?.()
      )
  },
})

function mountActions(order: Record<string, unknown>) {
  return mount(OrderTableActions, {
    props: { order: order as never },
    global: {
      directives: { hasPermi: {} },
      stubs: {
        ElDropdown: SlotStub('ElDropdown'),
        ElDropdownMenu: SlotStub('ElDropdownMenu'),
        ElTooltip: SlotStub('ElTooltip'),
        ElSpace: SlotStub('ElSpace'),
        ElButton: ButtonStub,
        ElIcon: SlotStub('ElIcon'),
        ElDropdownItem: DropdownItemStub,
        OperationPreviewDialog: true,
      },
    },
  })
}

function baseOrder(overrides: Record<string, unknown> = {}) {
  return {
    orderId: 1,
    orderNo: 'WO1',
    orderType: 'work_order',
    orderStatus: 8,
    canEdit: false,
    canConvertToWorkOrder: false,
    canStart: false,
    canComplete: false,
    canCancel: false,
    materialStatus: 0,
    materialOutboundId: null,
    productId: 1,
    productCode: 'P1',
    productName: '产品1',
    traceId: 'T1',
    ...overrides,
  }
}

describe('生产工单行内操作与更多菜单', () => {
  it('终态工单隐藏空壳与取消动作，换版/补料保留禁用并说明原因', () => {
    const wrapper = mountActions(baseOrder())
    const text = wrapper.text()

    expect(text).toContain('打印制造指令单')
    expect(text).not.toContain('打印订单')
    expect(text).not.toContain('复制订单')
    expect(text).not.toContain('导出订单')
    expect(text).not.toContain('取消订单')

    const disabledText = wrapper
      .findAll('.el-dropdown-menu__item.is-disabled')
      .map((item) => item.text())
      .join('|')
    expect(disabledText).toContain('作业规范换版')
    expect(disabledText).toContain('申请补料')
  })

  it('草稿把提交审核放到行内，菜单不再重复', () => {
    const wrapper = mountActions(baseOrder({ orderStatus: 0, canEdit: true, canCancel: true }))
    const submitButtons = wrapper.findAll('button').filter((b) => b.text() === '提交审核')

    expect(submitButtons).toHaveLength(1)
    expect(wrapper.text().match(/提交审核/g)).toHaveLength(1)
  })

  it('待审核把审核通过/驳回放到行内', () => {
    const wrapper = mountActions(baseOrder({ orderStatus: 1, canEdit: true, canCancel: true }))

    expect(wrapper.findAll('button').some((b) => b.text() === '审核通过')).toBe(true)
    expect(wrapper.findAll('button').some((b) => b.text() === '驳回')).toBe(true)
  })

  it('计划单不出现工单专属动作', () => {
    const wrapper = mountActions(
      baseOrder({ orderType: 'plan', orderStatus: 2, canConvertToWorkOrder: true })
    )
    const text = wrapper.text()

    expect(text).not.toContain('用料计算')
    expect(text).not.toContain('打印作业规范')
    expect(text).not.toContain('作业规范换版')
  })

  it('没有流水号时查看流水为禁用项', () => {
    const wrapper = mountActions(baseOrder({ traceId: '' }))
    const trace = wrapper
      .findAll('.el-dropdown-menu__item')
      .find((item) => item.text().includes('查看流水'))

    expect(trace?.classes()).toContain('is-disabled')
  })
})

it('未领料工单点击开始直接进入同一预检弹窗，未核验时确认禁用', async () => {
 const wrapper = mountActions(baseOrder({ orderStatus: 4, canStart: true }))
 await wrapper.findAll('button').find(b => b.text() === '开始执行')!.trigger('click')
 const preview = wrapper.findComponent({ name: 'OperationPreviewDialog' })
 expect(preview.props('confirmDisabled')).toBe(true)
 expect(preview.props('modelValue')).toBe(true)
 wrapper.unmount()
})

describe('工单油墨需求独立入口', () => {
  beforeEach(() => {
    permission.inkEdit = true
  })

  it('生产工单有权限时显示油墨需求行操作，点击带当前工单命令', async () => {
    const wrapper = mountActions(baseOrder({ orderStatus: 4 }))
    const button = wrapper.find('button[aria-label="油墨需求"]')
    expect(button.exists()).toBe(true)
    await button.trigger('click')
    expect(wrapper.emitted('more-action')).toEqual([['ink-demand']])
    wrapper.unmount()
  })

  it('无 ink:edit 权限、非生产工单或终态时隐藏油墨需求入口', () => {
    permission.inkEdit = false
    const noPerm = mountActions(baseOrder({ orderStatus: 4 }))
    expect(noPerm.find('button[aria-label="油墨需求"]').exists()).toBe(false)
    noPerm.unmount()

    permission.inkEdit = true
    const plan = mountActions(baseOrder({ orderType: 'plan', orderStatus: 2 }))
    expect(plan.find('button[aria-label="油墨需求"]').exists()).toBe(false)
    plan.unmount()

    const terminal = mountActions(baseOrder({ orderStatus: 8 }))
    expect(terminal.find('button[aria-label="油墨需求"]').exists()).toBe(false)
    terminal.unmount()
  })
})
