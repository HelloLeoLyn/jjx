import { describe, expect, it } from 'vitest'
import { defineComponent, reactive } from 'vue'
import { mount } from '@vue/test-utils'
import SearchForm from '../SearchForm.vue'

const Slot = defineComponent({ template: '<div><slot /></div>' })
const Button = defineComponent({
  emits: ['click'],
  template: '<button @click="$emit(\'click\')"><slot /></button>',
})
const Select = defineComponent({
  name: 'ElSelect',
  props: ['modelValue', 'multiple'],
  emits: ['update:modelValue', 'change'],
  template: '<div class="select"><slot /></div>',
})
const Option = defineComponent({ template: '<span />' })

describe('SearchForm 多选下拉', () => {
  it('多选字段透传 multiple，重置为空数组', async () => {
    const model = reactive<Record<string, unknown>>({ color: [] })
    const wrapper = mount(SearchForm, {
      props: {
        modelValue: model,
        fields: [
          {
            prop: 'color',
            label: '颜色',
            type: 'select',
            multiple: true,
            options: [
              { value: '红', label: '红' },
              { value: '黄绿', label: '黄绿' },
            ],
          },
        ],
      },
      global: {
        directives: { loading: {} },
        stubs: {
          ElCard: Slot,
          ElForm: Slot,
          ElFormItem: Slot,
          ElSelect: Select,
          ElOption: Option,
          ElButton: Button,
        },
      },
    })
    const select = wrapper.findComponent({ name: 'ElSelect' })
    expect(select.props('multiple')).toBe(true)
    await select.vm.$emit('update:modelValue', ['红', '黄绿'])
    await select.vm.$emit('change', ['红', '黄绿'])
    expect(model.color).toEqual(['红', '黄绿'])
    const reset = wrapper.findAll('button').find((button) => button.text() === '重置')
    await reset!.trigger('click')
    expect(model.color).toEqual([])
  })
})
