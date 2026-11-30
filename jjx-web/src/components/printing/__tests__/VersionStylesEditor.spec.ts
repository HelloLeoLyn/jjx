import { afterEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, ref } from 'vue'
import { flushPromises, mount } from '@vue/test-utils'
import { ElInput } from 'element-plus'
import VersionStylesEditor from '../VersionStylesEditor.vue'
import InkInput from '../InkInput.vue'
import type { FilmStyle } from '../printStyles'

vi.mock('@/api/inventory/material', () => ({ materialApi: { search: vi.fn() } }))
const wrappers: ReturnType<typeof mount>[] = []
function editor(initial: FilmStyle[] = [], filmName = '面板菲林') {
  const rows = ref(initial), name = ref(filmName)
  const wrapper = mount(defineComponent({ setup: () => () => h(VersionStylesEditor, {
    modelValue: rows.value, filmName: name.value,
    'onUpdate:modelValue': value => { rows.value = value },
  }) }))
  wrappers.push(wrapper)
  const add = async () => { await wrapper.findAll('button').find(button => button.text() === '添加样式')!.trigger('click'); await flushPromises() }
  const remove = async (index: number) => { await wrapper.findAll('button').filter(button => button.text() === '删除')[index].trigger('click'); await flushPromises() }
  return { wrapper, rows, name, add, remove }
}
afterEach(() => wrappers.splice(0).forEach(wrapper => wrapper.unmount()))

describe('菲林默认样式名称', () => {
  it('空版本默认一条；菲林名称后输入或修改时，自动名称同步', async () => {
    const { rows, name } = editor([], '')
    await flushPromises()
    expect(rows.value).toEqual([{ name: '', inkColor: '' }])
    name.value = '正面菲林'; await flushPromises()
    expect(rows.value[0].name).toBe('正面菲林')
  })
  it('第二条起给自动名称加序号，删除不改名，继续添加不复用旧序号', async () => {
    const { rows, add, remove } = editor(); await flushPromises()
    expect(rows.value[0].name).toBe('面板菲林')
    await add(); await add()
    expect(rows.value.map(row => row.name)).toEqual(['面板菲林-1', '面板菲林-2', '面板菲林-3'])
    await remove(0); await remove(0)
    expect(rows.value[0].name).toBe('面板菲林-3')
    await add()
    expect(rows.value.map(row => row.name)).toEqual(['面板菲林-3', '面板菲林-4'])
  })
  it('手改名称（包括清空）不再被自动覆盖，其余自动名称跟随菲林名称', async () => {
    const { wrapper, rows, name, add } = editor(); await flushPromises()
    wrapper.findAllComponents(ElInput)[0].vm.$emit('update:modelValue', '手工指定')
    await flushPromises(); await add()
    expect(rows.value.map(row => row.name)).toEqual(['手工指定', '面板菲林-2'])
    wrapper.findAllComponents(ElInput)[0].vm.$emit('update:modelValue', '')
    await flushPromises(); name.value = '新菲林'; await flushPromises()
    expect(rows.value.map(row => row.name)).toEqual(['', '新菲林-2'])
  })
  it('已有样式即使名称等于默认值也保留，新增续号不更改身份和油墨', async () => {
    const initial = [{ styleNo: 'YS01', name: '面板菲林', inkColor: '黑', inkNo: '黑墨', inkMaterialId: 1 },
      { styleNo: 'YS02', name: '面板菲林-8', inkColor: '红' }]
    const { rows, name, add } = editor(initial); await flushPromises(); await add()
    name.value = '新菲林'; await flushPromises()
    expect(rows.value.slice(0, 2)).toEqual(initial)
    expect(rows.value[2].name).toBe('新菲林-9')
    expect(initial).toHaveLength(2)
  })
  it('编辑色号及默认油墨不会取消自动名称，保存内容不带自动标记', async () => {
    const { wrapper, rows, name, add } = editor(); await flushPromises()
    wrapper.findAllComponents(ElInput)[1].vm.$emit('update:modelValue', 'C001')
    await flushPromises()
    wrapper.findComponent(InkInput).vm.$emit('change', { inkNo: '白墨', inkMaterialId: 2 })
    await flushPromises(); await add(); name.value = '白色菲林'; await flushPromises()
    expect(rows.value[0]).toEqual({ name: '白色菲林-1', inkColor: 'C001', inkNo: '白墨', inkMaterialId: 2 })
  })
  it('长菲林名称加序号后仍不超过样式名称100字限制', async () => {
    const { rows, add } = editor([], '甲'.repeat(100)); await flushPromises(); await add()
    expect(rows.value.every(row => row.name.length === 100)).toBe(true)
    expect(rows.value[0].name.endsWith('-1')).toBe(true)
    expect(rows.value[1].name.endsWith('-2')).toBe(true)
  })
})
