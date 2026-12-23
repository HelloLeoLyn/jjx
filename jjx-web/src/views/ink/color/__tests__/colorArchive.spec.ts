import { flushPromises, mount } from '@vue/test-utils'
import ElementPlus, { ElMessageBox } from 'element-plus'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import ColorPage from '../index.vue'
import ColorGroupSelect from '@/components/printing/ColorGroupSelect.vue'
import { colorArchiveApi } from '@/api/engineering/colorSample'

const mocks = vi.hoisted(() => ({ copyText: vi.fn(async () => true) }))
vi.mock('@/api/engineering/colorSample', () => ({
  colorArchiveApi: { list: vi.fn(), create: vi.fn(), update: vi.fn(), active: vi.fn() },
  UNGROUPED_COLOR_GROUP: '__ungrouped_color_group__',
  COLOR_BOOKS: ['PANTONE C', 'PANTONE U', 'RAL Classic'],
  COLOR_SOURCES: [
    { value: 'MANUAL', label: '手工' },
    { value: 'REFERENCE', label: '参考色卡' },
  ],
}))
vi.mock('@/utils/clipboard', () => ({ copyText: mocks.copyText }))

const sample = {
  id: 1,
  code: 'PANTONE 186 C',
  label: 'PANTONE 186 C',
  hex: '#C8102E',
  groups: ['红', '粉'],
  book: 'PANTONE C',
  source: 'REFERENCE',
  active: true,
}
const wrappers: ReturnType<typeof mount>[] = []
function render() {
  const w = mount(ColorPage, {
    global: {
      plugins: [ElementPlus],
      directives: { hasPermi: () => {} },
      stubs: {
        AppDialog: {
          props: ['modelValue'],
          template: '<div v-if="modelValue"><slot/><slot name="footer"/></div>',
        },
      },
    },
  })
  wrappers.push(w)
  return w
}
beforeEach(() => {
  vi.clearAllMocks()
  mocks.copyText.mockResolvedValue(true)
  vi.mocked(colorArchiveApi.list).mockResolvedValue({
    data: { records: [sample], total: 1, groups: ['红', '蓝', '客户专色'] },
  } as never)
  vi.mocked(colorArchiveApi.create).mockResolvedValue({} as never)
  vi.mocked(colorArchiveApi.update).mockResolvedValue({} as never)
  vi.mocked(colorArchiveApi.active).mockResolvedValue({} as never)
})
afterEach(() => {
  wrappers.splice(0).forEach((w) => w.unmount())
  vi.restoreAllMocks()
})

it('色号页合并为单页，默认仅启用项并显示色块、全部色组标签、HEX、RGB与复制', async () => {
  const w = render()
  await flushPromises()
  expect(colorArchiveApi.list).toHaveBeenCalledWith(
    expect.objectContaining({ active: true, pageNum: 1 })
  )
  expect(w.findAll('[role="tab"]')).toHaveLength(0)
  expect(w.findComponent({ name: 'ColorReferencePanel' }).exists()).toBe(false)
  expect(w.text()).toContain('PANTONE 186 C')
  expect(w.text()).toContain('#C8102E')
  expect(w.text()).toContain('200, 16, 46')
  expect(w.findAll('.color-list .group-tag').map((tag) => tag.text())).toEqual(['红', '粉'])
  expect(w.findAll('.color-detail .group-tag').map((tag) => tag.text())).toEqual(['红', '粉'])
  expect(w.find('.detail-swatch').exists()).toBe(true)
  await w.findAll('button').find((b) => b.text() === '复制 HEX')!.trigger('click')
  await flushPromises()
  expect(mocks.copyText).toHaveBeenCalledWith('#C8102E')
})

it('顶部可按色卡与状态筛选，查询参数随筛选变化', async () => {
  const w = render()
  await flushPromises()
  const selects = w.findAllComponents({ name: 'ElSelect' })
  expect(selects.length).toBeGreaterThanOrEqual(2)
  selects[0].vm.$emit('update:modelValue', 'PANTONE C')
  selects[0].vm.$emit('change', 'PANTONE C')
  selects[1].vm.$emit('update:modelValue', 'inactive')
  selects[1].vm.$emit('change', 'inactive')
  await flushPromises()
  expect(colorArchiveApi.list).toHaveBeenLastCalledWith(
    expect.objectContaining({ book: 'PANTONE C', active: false })
  )
})

it('手工新增提交色卡、多选色组、来源与色值', async () => {
  const w = render()
  await flushPromises()
  await w
    .findAll('button')
    .find((b) => b.text() === '新增色号')!
    .trigger('click')
  const state = (w.vm as any).$.setupState
  state.form.code = 'pantone 186 c'
  state.form.book = 'PANTONE C'
  state.form.groups = [' 红/粉 ', '蓝', '红/粉', '']
  state.form.source = 'MANUAL'
  state.form.hex = '#c8102e'
  await flushPromises()
  await w
    .findAll('button')
    .find((b) => b.text() === '保存')!
    .trigger('click')
  await flushPromises()
  expect(colorArchiveApi.create).toHaveBeenCalledWith({
    code: 'PANTONE 186 C',
    book: 'PANTONE C',
    groups: ['红/粉', '蓝'],
    hex: '#C8102E',
    source: 'MANUAL',
  })
})

it('停用档案经确认后调用停用接口并刷新', async () => {
  vi.spyOn(ElMessageBox, 'confirm').mockResolvedValue('confirm')
  const w = render()
  await flushPromises()
  await w
    .findAll('button')
    .find((b) => b.text() === '停用')!
    .trigger('click')
  await flushPromises()
  expect(colorArchiveApi.active).toHaveBeenCalledWith(1, false)
  expect(colorArchiveApi.list).toHaveBeenCalledTimes(2)
})

it('色组多选任一筛选在服务端分页，切换和清空回到第一页并保留色卡/状态/关键字', async () => {
  const w = render(); await flushPromises()
  const state = (w.vm as any).$.setupState
  state.page = 4; state.bookFilter = 'PANTONE C'; state.keyword = '186'
  const filter = w.findComponent(ColorGroupSelect)
  expect(filter.props('groups')).toContain('客户专色')
  expect(filter.props('creatable')).toBe(false)
  expect(filter.findComponent({ name: 'ElSelect' }).props('multiple')).toBe(true)
  filter.vm.$emit('update:modelValue', ['红', '蓝']); filter.vm.$emit('change', ['红', '蓝'])
  await flushPromises()
  expect(colorArchiveApi.list).toHaveBeenLastCalledWith(expect.objectContaining({ groups: ['红', '蓝'], ungrouped: undefined, pageNum: 1, book: 'PANTONE C', active: true, keyword: '186' }))
  state.page = 3
  filter.vm.$emit('update:modelValue', ['__ungrouped_color_group__']); filter.vm.$emit('change', ['__ungrouped_color_group__'])
  await flushPromises()
  expect(colorArchiveApi.list).toHaveBeenLastCalledWith(expect.objectContaining({ groups: undefined, ungrouped: true, pageNum: 1 }))
  filter.vm.$emit('update:modelValue', []); filter.vm.$emit('change', [])
  await flushPromises()
  expect(colorArchiveApi.list).toHaveBeenLastCalledWith(expect.objectContaining({ groups: undefined, ungrouped: undefined, pageNum: 1 }))
})
it('编辑色号可多选已有色组或手工录入自定义分组，保存保留色号和HEX', async () => {
  const w = render(); await flushPromises()
  await w.findAll('button').find(b => b.text() === '编辑')!.trigger('click')
  await flushPromises()
  const editor = w.findAllComponents(ColorGroupSelect).find(c => c.props('creatable'))!
  expect(editor.exists()).toBe(true)
  const select = editor.findComponent({ name: 'ElSelect' })
  expect(select.props('allowCreate')).toBe(true)
  expect(select.props('filterable')).toBe(true)
  expect(select.props('multiple')).toBe(true)
  select.vm.$emit('update:modelValue', ['客户专用色组', '蓝'])
  await flushPromises()
  await w.findAll('button').find(b => b.text() === '保存')!.trigger('click')
  await flushPromises()
  expect(colorArchiveApi.update).toHaveBeenCalledWith(1, expect.objectContaining({ code: sample.code, hex: sample.hex, groups: ['客户专用色组', '蓝'] }))
  expect(w.text()).toContain('参考分类')
})
it('公共色组选择器多选回显历史分组与旧单值、处理未分组互斥，未分组仅在筛选出现', async () => {
  const w = mount(ColorGroupSelect, { props: { modelValue: ['历史组'], groups: ['红', '红'], creatable: true }, global: { plugins: [ElementPlus] } })
  wrappers.push(w)
  const select = w.findComponent({ name: 'ElSelect' })
  expect(select.props('multiple')).toBe(true)
  expect(select.props('allowCreate')).toBe(true)
  const options = w.findAllComponents({ name: 'ElOption' })
  expect(options.map(o => o.props('value'))).toEqual(['红', '历史组'])
  select.vm.$emit('update:modelValue', undefined); select.vm.$emit('change', undefined)
  expect(w.emitted('update:modelValue')?.at(-1)).toEqual([[]])
  expect(w.emitted('change')?.at(-1)).toEqual([[]])
  await w.setProps({ modelValue: '旧单选组' })
  expect(w.findAllComponents({ name: 'ElOption' }).map(o => o.props('value'))).toContain('旧单选组')
  await w.setProps({ includeUngrouped: true, creatable: false, modelValue: ['红'] })
  expect(w.findAllComponents({ name: 'ElOption' }).map(o => o.props('value'))).toContain('__ungrouped_color_group__')
  select.vm.$emit('update:modelValue', ['红', '__ungrouped_color_group__'])
  expect(w.emitted('update:modelValue')?.at(-1)).toEqual([['__ungrouped_color_group__']])
  await w.setProps({ modelValue: ['__ungrouped_color_group__'] })
  select.vm.$emit('update:modelValue', ['__ungrouped_color_group__', '红'])
  expect(w.emitted('update:modelValue')?.at(-1)).toEqual([['红']])
})
it('空色组明确显示未分组，不把加载失败当空分类', async () => {
  vi.mocked(colorArchiveApi.list).mockResolvedValueOnce({ data: { records: [{ ...sample, groups: [] }], total: 1, groups: ['红'] } } as never)
  const w = render(); await flushPromises()
  expect(w.find('.color-detail').text()).toContain('未分组')
  expect(w.findAll('.color-detail .group-tag')).toHaveLength(0)
  vi.mocked(colorArchiveApi.list).mockRejectedValueOnce(new Error('列表读取失败'))
  await w.findAll('button').find(b => b.text() === '查询')!.trigger('click'); await flushPromises()
  expect(w.text()).toContain('列表读取失败')
})
