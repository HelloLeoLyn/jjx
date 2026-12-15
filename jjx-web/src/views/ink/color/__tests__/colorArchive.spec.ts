import { flushPromises, mount } from '@vue/test-utils'
import ElementPlus, { ElMessageBox } from 'element-plus'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import ColorPage from '../index.vue'
import { colorArchiveApi } from '@/api/engineering/colorSample'

const mocks = vi.hoisted(() => ({ copyText: vi.fn(async () => true) }))
vi.mock('@/api/engineering/colorSample', () => ({
  colorArchiveApi: { list: vi.fn(), create: vi.fn(), update: vi.fn(), active: vi.fn() },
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
  group: '红/粉',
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
    data: { records: [sample], total: 1 },
  } as never)
  vi.mocked(colorArchiveApi.create).mockResolvedValue({} as never)
  vi.mocked(colorArchiveApi.update).mockResolvedValue({} as never)
  vi.mocked(colorArchiveApi.active).mockResolvedValue({} as never)
})
afterEach(() => {
  wrappers.splice(0).forEach((w) => w.unmount())
  vi.restoreAllMocks()
})

it('色号页合并为单页，默认仅启用项并显示色块、HEX、RGB与复制', async () => {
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

it('手工新增提交色卡、色组、来源与色值', async () => {
  const w = render()
  await flushPromises()
  await w
    .findAll('button')
    .find((b) => b.text() === '新增色号')!
    .trigger('click')
  const state = (w.vm as any).$.setupState
  state.form.code = 'pantone 186 c'
  state.form.book = 'PANTONE C'
  state.form.group = '红/粉'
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
    group: '红/粉',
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
