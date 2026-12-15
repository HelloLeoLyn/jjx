import { flushPromises, mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import PrintRequirementsEditor from '../PrintRequirementsEditor.vue'
import { printDescription, readPrintRequirements, preservePrintDirection } from '@/utils/printRequirements'

it('正反方向互斥，要求标签可组合，清除方向不丢标签', async () => {
  const w = mount(PrintRequirementsEditor, { props: { modelValue: JSON.stringify({ direction: '正印', tags: ['打底'] }) } })
  w.findComponent({ name: 'ElRadioGroup' }).vm.$emit('change', '反印')
  await flushPromises()
  let value = w.emitted('update:modelValue')!.at(-1)![0] as string
  expect(JSON.parse(value)).toEqual({ direction: '反印', tags: ['打底'] })
  await w.setProps({ modelValue: value })
  w.findAllComponents({ name: 'ElCheckTag' }).find(tag => tag.text() === '遮光')!.vm.$emit('change', true)
  await flushPromises()
  value = w.emitted('update:modelValue')!.at(-1)![0] as string
  expect(JSON.parse(value)).toEqual({ direction: '反印', tags: ['打底', '遮光'] })
  await w.setProps({ modelValue: value })
  await w.findComponent({ name: 'ElButton' }).trigger('click')
  expect(JSON.parse(w.emitted('update:modelValue')!.at(-1)![0] as string)).toEqual({ direction: '', tags: ['打底', '遮光'] })
  w.unmount()
})
it('历史正反印回显为方向，原印刷方式和显式清空保持各自含义', () => {
  expect(readPrintRequirements(null, '反印')).toEqual({ direction: '反印', tags: [] })
  expect(printDescription({ printSide: '丝印', printOptions: '{"direction":"反印","tags":["遮光"]}' })).toBe('丝印 / 反印 / 遮光')
  expect(readPrintRequirements('{"direction":"","tags":[]}', '反印').direction).toBe('')
})

it('旧方向字段改为印刷方式之前承接方向，已有独立要求原样保留', () => {
  expect(JSON.parse(preservePrintDirection('', '反印'))).toEqual({ direction: '反印', tags: [] })
  const options = '{"direction":"正印","tags":["遮光"]}'
  expect(preservePrintDirection(options, '丝印')).toBe(options)
})
