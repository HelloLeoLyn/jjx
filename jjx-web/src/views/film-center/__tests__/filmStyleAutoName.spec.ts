import { flushPromises, mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import { describe, expect, it, vi } from 'vitest'
import FilmStyleRowsEditor from '../components/FilmStyleRowsEditor.vue'
import { filmStyleNameFromColorGroups, newFilmStyleRow } from '../components/filmSpecEditor'
import type { ColorSample } from '@/api/engineering/colorSample'

vi.mock('@/components/printing/ColorCodePicker.vue', () => ({
  default: {
    name: 'ColorCodePicker',
    props: ['modelValue'],
    emits: ['update:modelValue', 'pick'],
    template: '<div class="color-code-picker" />',
  },
}))

const sample: ColorSample = { code: 'RAL 5005', label: 'RAL 5005', groups: ['蓝', '客户专用'] }

function rowWithDirection(direction = '正印') {
  return {
    ...newFilmStyleRow(1),
    printOptions: JSON.stringify({ direction, tags: [] }),
  }
}

async function mountWith(row: any) {
  const wrapper = mount(FilmStyleRowsEditor, {
    props: { rows: [row] },
    global: { stubs: { FilmStyleImageActions: true, FilmPrintDescriptionDialog: true } },
  })
  await nextTick()
  await flushPromises()
  await nextTick()
  return { wrapper, picker: wrapper.findComponent({ name: 'ColorCodePicker' }) }
}

describe('菲林规范色版行名称自动带入', () => {
  it('按印刷方向 + 全部色组直接拼接，不补色字', () => {
    expect(filmStyleNameFromColorGroups('正印', ['蓝'])).toBe('正印蓝')
    expect(filmStyleNameFromColorGroups('反印', ['蓝', '客户专用'])).toBe('反印蓝客户专用')
    expect(filmStyleNameFromColorGroups('正印', ['蓝', '蓝'])).toBe('正印蓝')
    expect(filmStyleNameFromColorGroups('正印', [])).toBe('')
    expect(filmStyleNameFromColorGroups('', ['蓝'])).toBe('')
  })

  it('空白名称在色号选择后带入全部色组；已有名称不被覆盖', async () => {
    const row = rowWithDirection()
    const { wrapper, picker } = await mountWith(row)
    picker.vm.$emit('update:modelValue', sample.code)
    picker.vm.$emit('pick', sample)
    await nextTick()
    expect(row.name).toBe('正印蓝客户专用')

    const manual = { ...rowWithDirection(), name: '手工名称' }
    const second = await mountWith(manual)
    second.picker.vm.$emit('pick', sample)
    await nextTick()
    expect(manual.name).toBe('手工名称')
    wrapper.unmount()
    second.wrapper.unmount()
  })

  it('先选色组再改方向会带入；清空名称后下一次方向变化会重新带入', async () => {
    const row = { ...newFilmStyleRow(1), printOptions: '' }
    const { wrapper, picker } = await mountWith(row)
    picker.vm.$emit('pick', sample)
    await nextTick()
    expect(row.name).toBe('')

    const state = (wrapper.vm as any).$.setupState
    state.onDirectionChange(row, '正印')
    expect(row.name).toBe('正印蓝客户专用')

    row.name = ''
    state.onDirectionChange(row, '反印')
    expect(row.name).toBe('反印蓝客户专用')
    wrapper.unmount()
  })

  it('手工色号、清空色号和没有色组时不自动填', async () => {
    const row = rowWithDirection()
    const { wrapper, picker } = await mountWith(row)
    picker.vm.$emit('update:modelValue', 'CUSTOM-COLOR')
    await nextTick()
    expect(row.name).toBe('')

    picker.vm.$emit('update:modelValue', sample.code)
    picker.vm.$emit('pick', { ...sample, groups: [] })
    await nextTick()
    expect(row.name).toBe('')
    wrapper.unmount()
  })

  it('名称已有内容时后续改色不改名；清空后再次选色才从新色组带入', async () => {
    const row = rowWithDirection()
    const { wrapper, picker } = await mountWith(row)
    picker.vm.$emit('pick', sample)
    await nextTick()
    expect(row.name).toBe('正印蓝客户专用')

    picker.vm.$emit('update:modelValue', 'RAL 5015')
    picker.vm.$emit('pick', { code: 'RAL 5015', label: 'RAL 5015', groups: ['浅蓝'] })
    await nextTick()
    expect(row.name).toBe('正印蓝客户专用')

    row.name = ''
    picker.vm.$emit('pick', { code: 'RAL 5015', label: 'RAL 5015', groups: ['浅蓝'] })
    await nextTick()
    expect(row.name).toBe('正印浅蓝')
    wrapper.unmount()
  })
})
