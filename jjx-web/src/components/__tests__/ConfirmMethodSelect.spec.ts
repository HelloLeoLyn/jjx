import { beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent } from 'vue'
import { mount } from '@vue/test-utils'
import ConfirmMethodSelect from '../ConfirmMethodSelect.vue'

const mocks = vi.hoisted(() => ({ useDict: vi.fn() }))
vi.mock('@/composables/useDict', async () => {
  const { ref } = await import('vue')
  return {
    useDict: (...args: unknown[]) => {
      mocks.useDict(...args)
      return {
        options: ref([
          { itemKey: 'sign', itemValue: '签字回传', label: '签字回传' },
          { itemKey: 'email', itemValue: '邮件确认', label: '邮件确认' },
          { itemKey: 'wechat', itemValue: '微信确认', label: '微信确认' },
          { itemKey: 'phone', itemValue: '电话确认', label: '电话确认' },
          { itemKey: 'other', itemValue: '其他', label: '其他' },
        ]),
        loading: ref(false),
      }
    },
  }
})

const Select = defineComponent({
  name: 'ElSelect',
  props: ['modelValue', 'placeholder', 'disabled', 'clearable', 'loading'],
  emits: ['update:modelValue'],
  template: '<div class="select"><slot /></div>',
})
const Option = defineComponent({
  name: 'ElOption',
  props: ['label', 'value'],
  template: '<div class="option" :data-value="value">{{ label }}</div>',
})
const stubs = { ElSelect: Select, ElOption: Option }

beforeEach(() => {
  vi.clearAllMocks()
})

describe('确认方式选择器', () => {
  it('读取客户确认方式字典并渲染五个选项', async () => {
    const wrapper = mount(ConfirmMethodSelect, { props: { modelValue: '' }, global: { stubs } })
    expect(mocks.useDict).toHaveBeenCalledWith('sales_confirm_method')
    expect(wrapper.findAll('.option').map((node) => node.text())).toEqual([
      '签字回传', '邮件确认', '微信确认', '电话确认', '其他',
    ])
    expect(wrapper.findComponent({ name: 'ElSelect' }).props('modelValue')).toBe('')
    wrapper.unmount()
  })

  it('选中后抛出中文确认方式，供表单直接落库', async () => {
    const wrapper = mount(ConfirmMethodSelect, { props: { modelValue: '' }, global: { stubs } })
    wrapper.findComponent({ name: 'ElSelect' }).vm.$emit('update:modelValue', '邮件确认')
    expect(wrapper.emitted('update:modelValue')).toEqual([['邮件确认']])
    wrapper.unmount()
  })
})
