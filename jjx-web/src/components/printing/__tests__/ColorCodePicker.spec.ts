import { flushPromises, mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import ColorCodePicker from '../ColorCodePicker.vue'
import { colorArchiveApi, colorSampleApi } from '@/api/engineering/colorSample'

const mocks = vi.hoisted(() => ({ canEdit: true }))
vi.mock('@/store/modules/user', () => ({
  useUserStore: () => ({
    hasPermission: (permission: string) => (permission === 'ink:edit' ? mocks.canEdit : false),
  }),
}))
vi.mock('@/api/engineering/colorSample', () => ({
  colorSampleApi: { list: vi.fn() },
  colorArchiveApi: { list: vi.fn(), create: vi.fn() },
  COLOR_BOOKS: ['PANTONE C', 'PANTONE U', 'RAL Classic'],
}))
const dialogStub = {
  props: ['modelValue'],
  template: '<div v-if="modelValue"><slot/><slot name="footer"/></div>',
}
const mountOptions = {
  global: {
    plugins: [ElementPlus],
    stubs: { AppDialog: dialogStub },
  },
}

beforeEach(() => {
  vi.clearAllMocks()
  mocks.canEdit = true
  vi.mocked(colorArchiveApi.list).mockResolvedValue({
    data: { records: [], total: 0, groups: ['红', '蓝'] },
  } as never)
})

describe('色号选择器：色号带出屏幕色值', () => {
  it('已建档色号抛 pick 并带 hex；未建档文本不回填', async () => {
    const sample = { code: 'PANTONE 186 C', label: 'PANTONE 186 C', groups: ['红', '粉'], hex: '#C8102E' }
    vi.mocked(colorSampleApi.list).mockResolvedValue({ data: [sample] } as never)

    const wrapper = mount(ColorCodePicker, {
      props: { modelValue: '' },
      ...mountOptions,
    })
    await flushPromises()

    const select = wrapper.findComponent({ name: 'ElSelect' })
    expect(select.props('allowCreate')).toBe(false)
    select.vm.$emit('update:modelValue', 'PANTONE 186 C')
    await flushPromises()

    expect(wrapper.emitted('update:modelValue')!.at(-1)).toEqual(['PANTONE 186 C'])
    expect(wrapper.emitted('pick')!.at(-1)).toEqual([sample])

    select.vm.$emit('update:modelValue', 'RAL 9011')
    await flushPromises()

    expect(wrapper.emitted('update:modelValue')!.at(-1)).toEqual(['PANTONE 186 C'])
    expect(wrapper.emitted('pick')!.length).toBe(1)
    wrapper.unmount()
  })

  it('接口不可用时不放行任意文本', async () => {
    vi.mocked(colorSampleApi.list).mockRejectedValue(new Error('offline'))

    const wrapper = mount(ColorCodePicker, {
      props: { modelValue: '' },
      ...mountOptions,
    })
    await flushPromises()

    wrapper.findComponent({ name: 'ElSelect' }).vm.$emit('update:modelValue', 'PANTONE 300C')
    await flushPromises()

    expect(wrapper.emitted('update:modelValue')).toBeUndefined()
    expect(wrapper.emitted('pick')).toBeUndefined()
    wrapper.unmount()
  })
})

it('菲林手工模式允许未建档色号，保留原始色号内容，不创建公共档案或抛出色样', async () => {
  vi.mocked(colorSampleApi.list).mockResolvedValue({ data: [] } as never)
  const wrapper = mount(ColorCodePicker, {
    props: { allowManual: true, modelValue: '旧客户色' },
    ...mountOptions,
  })
  await flushPromises()
  const select = wrapper.findComponent({ name: 'ElSelect' })
  expect(select.props('allowCreate')).toBe(true)
  select.vm.$emit('update:modelValue', ' 客户色-A ')
  await flushPromises()
  expect(wrapper.emitted('update:modelValue')!.at(-1)).toEqual(['客户色-A'])
  expect(wrapper.emitted('pick')).toBeUndefined()
  wrapper.unmount()
})

it('色号输入框左侧显示当前色块，未知色号显示虚线空色块', async () => {
  const sample = { code: 'PANTONE 186 C', label: 'PANTONE 186 C', groups: ['红', '粉'], hex: '#C8102E' }
  vi.mocked(colorSampleApi.list).mockResolvedValue({ data: [sample] } as never)
  const known = mount(ColorCodePicker, {
    props: { modelValue: 'PANTONE 186 C' },
    ...mountOptions,
  })
  await flushPromises()
  const swatch = known.find('.color-code-current')
  expect(swatch.exists()).toBe(true)
  expect(swatch.classes()).not.toContain('empty')
  expect(swatch.attributes('aria-label')).toContain('#C8102E')
  known.unmount()

  vi.mocked(colorSampleApi.list).mockResolvedValue({ data: [] } as never)
  const unknown = mount(ColorCodePicker, {
    props: { modelValue: '客户色-X' },
    ...mountOptions,
  })
  await flushPromises()
  const empty = unknown.find('.color-code-current')
  expect(empty.exists()).toBe(true)
  expect(empty.classes()).toContain('empty')
  expect(empty.attributes('aria-label')).toContain('未收录屏幕色值')
  unknown.unmount()
})

it('有 ink:edit 权限时输入未建档色号可新建并选中，无权限时不显示入口', async () => {  vi.mocked(colorSampleApi.list).mockResolvedValue({ data: [] } as never)
  vi.mocked(colorArchiveApi.create).mockResolvedValue({} as never)
  const wrapper = mount(ColorCodePicker, {
    props: { modelValue: '' },
    ...mountOptions,
  })
  await flushPromises()
  const state = (wrapper.vm as any).$.setupState
  await state.search('PANTONE 186 C')
  await flushPromises()
  expect(state.canCreate).toBe(true)
  expect(wrapper.text()).not.toContain('新建色号「PANTONE 186 C」')

  state.openCreate()
  await flushPromises()
  const dialog = wrapper.findComponent({ name: 'ColorCodeCreateDialog' })
  expect(dialog.exists()).toBe(true)
  expect(dialog.props('groups')).toEqual(['红', '蓝'])
  const dialogState = (dialog.vm as any).$.setupState
  expect(dialogState.form.code).toBe('PANTONE 186 C')
  dialogState.form.book = 'PANTONE C'
  dialogState.form.groups = ['红', '粉']
  dialogState.form.hex = '#C8102E'
  await flushPromises()
  await wrapper
    .findAll('button')
    .find((button) => button.text() === '保存')!
    .trigger('click')
  await flushPromises()

  expect(colorArchiveApi.create).toHaveBeenCalledWith({
    code: 'PANTONE 186 C',
    book: 'PANTONE C',
    groups: ['红', '粉'],
    hex: '#C8102E',
    source: 'MANUAL',
  })
  expect(colorSampleApi.list).toHaveBeenLastCalledWith({
    keyword: 'PANTONE 186 C',
    limit: 100,
  })
  expect(wrapper.emitted('update:modelValue')!.at(-1)).toEqual(['PANTONE 186 C'])
  expect(wrapper.emitted('pick')!.at(-1)![0]).toMatchObject({
    code: 'PANTONE 186 C',
    hex: '#C8102E',
    book: 'PANTONE C',
  })

  mocks.canEdit = false
  const forbidden = mount(ColorCodePicker, {
    props: { modelValue: '' },
    ...mountOptions,
  })
  await flushPromises()
  const forbiddenState = (forbidden.vm as any).$.setupState
  await forbiddenState.search('PANTONE 186 C')
  await flushPromises()
  expect(forbiddenState.canCreate).toBe(false)
  forbiddenState.openCreate()
  await flushPromises()
  expect(forbidden.findComponent({ name: 'ColorCodeCreateDialog' }).find('[data-field="色号"]').exists()).toBe(false)
  wrapper.unmount()
  forbidden.unmount()
})
