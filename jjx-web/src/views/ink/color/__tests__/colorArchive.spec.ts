import { flushPromises, mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import ColorPage from '../index.vue'
import ColorReferencePanel from '@/components/printing/ColorReferencePanel.vue'
import { colorArchiveApi } from '@/api/engineering/colorSample'
import { ElMessageBox } from 'element-plus'
vi.mock('@/api/engineering/colorSample', () => ({
  colorArchiveApi: { list: vi.fn(), create: vi.fn(), update: vi.fn(), active: vi.fn() },
}))
vi.mock('@/utils/colorReference', async (original) => ({
  ...(await original<typeof import('@/utils/colorReference')>()),
  loadColorReferences: vi.fn(async () => [
    { code: 'RAL 9011', book: 'ral-classic', hex: '#292C2F' },
  ]),
}))
const sample = {
  id: 1,
  code: 'PANTONE 032C',
  label: '红色',
  hex: '#FF0000',
  group: '',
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
  vi.mocked(colorArchiveApi.list).mockResolvedValue({
    data: { records: [sample], total: 1 },
  } as never)
  vi.mocked(colorArchiveApi.create).mockResolvedValue({} as never)
})
afterEach(() => {
  wrappers.splice(0).forEach((w) => w.unmount())
  vi.restoreAllMocks()
})
it('色号档案默认仅启用项，并显示参考查色页签', async () => {
  const w = render()
  await flushPromises()
  expect(colorArchiveApi.list).toHaveBeenCalledWith(expect.objectContaining({ active: true }))
  expect(w.text()).toContain('PANTONE 032C')
  expect(w.text()).toContain('参考查色')
  await w.get('input[type="checkbox"]').setValue(true)
  await flushPromises()
  expect(colorArchiveApi.list).toHaveBeenLastCalledWith(
    expect.objectContaining({ active: undefined })
  )
})
it('新增档案提交大写色号和HEX', async () => {
  const w = render()
  await flushPromises()
  await w
    .findAll('button')
    .find((b) => b.text() === '新增色号')!
    .trigger('click')
  const inputs = w.findAllComponents({ name: 'ElFormItem' }).map((i) => i.find('input'))
  await inputs[0].setValue('pantone 032c')
  await inputs[3].setValue('#ff0000')
  await w
    .findAll('button')
    .find((b) => b.text() === '保存')!
    .trigger('click')
  await flushPromises()
  expect(colorArchiveApi.create).toHaveBeenCalledWith(
    expect.objectContaining({ code: 'PANTONE 032C', hex: '#FF0000' })
  )
})
it('参考查色选中后可一键入档，静态整套色卡不会批量写入', async () => {
  const w = render()
  await flushPromises()
  await w
    .findAll('[role="tab"]')
    .find((b) => b.text() === '参考查色')!
    .trigger('click')
  await flushPromises()
  expect(w.findComponent(ColorReferencePanel).exists()).toBe(true)
  await w
    .findAll('button')
    .find((b) => b.text() === '加入色号档案')!
    .trigger('click')
  await flushPromises()
  expect(colorArchiveApi.create).toHaveBeenCalledExactlyOnceWith({
    code: 'RAL 9011',
    label: 'RAL 9011',
    group: 'ral-classic',
    hex: '#292C2F',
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
