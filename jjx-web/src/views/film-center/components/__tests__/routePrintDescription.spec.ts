import { mount, flushPromises } from '@vue/test-utils'
import { defineComponent } from 'vue'
import { afterEach, expect, it } from 'vitest'
import Description from '../FilmPrintDescriptionDialog.vue'
const Slot = defineComponent({ template: '<section><slot /><slot name="footer" /></section>' })
const wrappers: any[] = []
afterEach(() => wrappers.splice(0).forEach((w) => w.unmount()))
async function open(disabled = false) {
  const w = mount(Description, {
    props: {
      modelValue: false,
      title: '印刷说明 · 第一行',
      printMethod: '丝印',
      printOptions: '{"direction":"反印","tags":["遮光"]}',
      note: '原备注',
      disabled,
      confirmText: '确定',
      saveHint: '随工艺路线统一保存',
    },
    global: { stubs: { AppDialog: Slot } },
  })
  wrappers.push(w)
  await w.setProps({ modelValue: true })
  await flushPromises()
  return w
}
it('取消丢弃本地草稿，重新打开回显原值，确定保留独立印刷方向', async () => {
  const w = await open()
  await w.find('textarea').setValue('取消内容')
  await w
    .findAll('button')
    .find((b) => b.text() === '取消')!
    .trigger('click')
  expect(w.emitted('save')).toBeUndefined()
  await w.setProps({ modelValue: false })
  await w.setProps({ modelValue: true })
  await flushPromises()
  expect((w.find('textarea').element as HTMLTextAreaElement).value).toBe('原备注')
  await w.find('textarea').setValue('确认内容')
  await w
    .findAll('button')
    .find((b) => b.text() === '确定')!
    .trigger('click')
  expect(w.emitted('save')![0][0]).toEqual({
    printMethod: '丝印',
    printOptions: '{"direction":"反印","tags":["遮光"]}',
    note: '确认内容',
  })
})
it('引用资料只读仍能关闭，默认菲林文案不被路线覆盖', async () => {
  const w = await open(true)
  expect(w.find('textarea').attributes('disabled')).toBeDefined()
  expect(w.findAll('button').some((b) => b.text() === '确定')).toBe(false)
  expect(w.text()).toContain('关闭')
  const original = mount(Description, {
    props: { modelValue: false },
    global: { stubs: { AppDialog: Slot } },
  })
  wrappers.push(original)
  expect(original.text()).toContain('建档并发布 V1')
  expect(original.text()).not.toContain('随工艺路线统一保存')
})
