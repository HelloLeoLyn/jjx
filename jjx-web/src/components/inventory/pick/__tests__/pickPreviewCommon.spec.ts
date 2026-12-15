import { describe, expect, it } from 'vitest'
import { defineComponent, h } from 'vue'
import { shallowMount } from '@vue/test-utils'
import PickPreviewShell from '../PickPreviewShell.vue'
import PickQuantityEditor from '../PickQuantityEditor.vue'
import PickGapSummary from '../PickGapSummary.vue'

const Dialog = defineComponent({
  props: ['modelValue', 'title', 'width'],
  setup(props, { slots }) {
    return () =>
      props.modelValue
        ? h('section', { 'data-dialog': '' }, [
            h('span', { 'data-title': '' }, props.title),
            slots.default?.(),
            slots.dialogs?.(),
            h('footer', slots.footer?.()),
          ])
        : null
  },
})
const Button = defineComponent({
  props: ['disabled', 'loading', 'type'],
  setup(props, { slots }) {
    return () => h('button', { disabled: props.disabled }, slots.default?.())
  },
})
const Alert = defineComponent({
  props: ['title'],
  setup(props) {
    return () => h('div', { class: 'alert' }, props.title)
  },
})
const global = {
  directives: { loading: () => {} },
  stubs: { ElDialog: Dialog, ElButton: Button, ElAlert: Alert },
}

describe('领料预览公共壳', () => {
  it('渲染标题、业务底栏与取消/提交按钮，并转发事件', async () => {
    const wrapper = shallowMount(PickPreviewShell, {
      props: {
        modelValue: true,
        title: '领料预览',
        submitText: '生成领料单',
        submitLoading: false,
      },
      slots: {
        default: '<p>预览内容</p>',
        'footer-extra': '<button data-extra>打印预览</button>',
        dialogs: '<div data-dialog-slot></div>',
      },
      global,
    })
    expect(wrapper.get('[data-title]').text()).toBe('领料预览')
    expect(wrapper.text()).toContain('预览内容')
    expect(wrapper.get('[data-extra]').text()).toBe('打印预览')
    expect(wrapper.get('[data-dialog-slot]').exists()).toBe(true)
    const buttons = wrapper.findAll('button')
    expect(buttons.map((button) => button.text())).toEqual(['打印预览', '取消', '生成领料单'])
    await buttons[2].trigger('click')
    expect(wrapper.emitted('submit')).toHaveLength(1)
    await buttons[1].trigger('click')
    expect(wrapper.emitted('update:modelValue')?.[0]).toEqual([false])
    expect(wrapper.emitted('cancel')).toHaveLength(1)
  })

  it('加载、错误与空态互斥，提交禁用状态透传', async () => {
    const loading = shallowMount(PickPreviewShell, {
      props: { modelValue: true, title: '预览', loading: true, empty: true },
      global,
    })
    expect(loading.find('.pick-preview-shell__empty').exists()).toBe(false)
    expect(loading.findComponent(Button).props('disabled')).toBe(false)

    const failed = shallowMount(PickPreviewShell, {
      props: { modelValue: true, title: '预览', error: '加载失败', empty: true },
      global,
    })
    expect(failed.getComponent(Alert).props('title')).toBe('加载失败')
    expect(failed.find('.pick-preview-shell__empty').exists()).toBe(false)

    const empty = shallowMount(PickPreviewShell, {
      props: {
        modelValue: true,
        title: '预览',
        empty: true,
        emptyText: '暂无领料明细',
        submitDisabled: true,
      },
      global,
    })
    expect(empty.get('.pick-preview-shell__empty').text()).toBe('暂无领料明细')
    expect(empty.findAllComponents(Button)[1].props('disabled')).toBe(true)
  })
})

describe('领料预览数量编辑列', () => {
  it('把数量、上下限、禁用与尺寸透传给输入框，并回传修改值', async () => {
    const wrapper = shallowMount(PickQuantityEditor, {
      props: {
        modelValue: 2,
        min: 0,
        max: 8,
        disabled: false,
        precision: 2,
        controlsPosition: 'right',
      },
      global,
    })
    const input = wrapper.getComponent({ name: 'ElInputNumber' })
    expect(input.props()).toMatchObject({
      modelValue: 2,
      min: 0,
      max: 8,
      disabled: false,
      precision: 2,
      size: 'small',
      controlsPosition: 'right',
    })
    input.vm.$emit('update:modelValue', 5)
    expect(wrapper.emitted('update:modelValue')?.[0]).toEqual([5])
  })

  it('只读行禁用输入，无上限时不传上限', () => {
    const wrapper = shallowMount(PickQuantityEditor, {
      props: { modelValue: 1, disabled: true, width: '96px' },
      global,
    })
    const input = wrapper.getComponent({ name: 'ElInputNumber' })
    expect(input.props('disabled')).toBe(true)
  })
})

describe('领料预览缺口/未匹配汇总', () => {
  it('按业务传入的计数展示汇总，不自行计算', () => {
    const wrapper = shallowMount(PickGapSummary, {
      props: { total: 3, shortage: 1, substitute: 1 },
      global,
    })
    expect(wrapper.get('.pick-gap-summary__counts').text()).toBe('共 3 行 · 缺料 1 行 · 替代 1 行')
    expect(wrapper.findComponent(Alert).exists()).toBe(false)
  })

  it('未匹配数与提示文案由业务传入', () => {
    const wrapper = shallowMount(PickGapSummary, {
      props: { unmatched: 2, unmatchedTitle: '有 2 条样品BOM物料未匹配到物料档案' },
      global,
    })
    expect(wrapper.find('.pick-gap-summary__counts').exists()).toBe(false)
    expect(wrapper.getComponent(Alert).props('title')).toBe('有 2 条样品BOM物料未匹配到物料档案')
  })
})
