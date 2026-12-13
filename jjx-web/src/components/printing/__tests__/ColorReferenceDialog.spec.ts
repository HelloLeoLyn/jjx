import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import ColorReferenceDialog from '../ColorReferenceDialog.vue'
import { loadColorReferences } from '@/utils/colorReference'

const mocks = vi.hoisted(() => ({
  load: vi.fn(),
  copy: vi.fn(),
  success: vi.fn(),
  warning: vi.fn(),
}))
vi.mock('@/utils/colorReference', async (original) => ({
  ...(await original<typeof import('@/utils/colorReference')>()),
  loadColorReferences: mocks.load,
}))
vi.mock('@/utils/clipboard', () => ({ copyText: mocks.copy }))
vi.mock('element-plus', async (original) => ({
  ...(await original<typeof import('element-plus')>()),
  ElMessage: { success: mocks.success, warning: mocks.warning },
}))
const rows = [
  { book: 'ral-classic', code: 'RAL 9011', name: 'Graphite black', hex: '#292C2F' },
  { book: 'pantone-c', code: 'PANTONE 186 C', hex: '#C8102E' },
  { book: 'pantone-u', code: 'PANTONE 186 U', hex: '#D2515E' },
]
const wrappers: ReturnType<typeof mount>[] = []
function render(open = true) {
  const wrapper = mount(ColorReferenceDialog, {
    props: { modelValue: open },
    global: {
      plugins: [ElementPlus],
      directives: { hasPermi: () => {} },
      stubs: {
        AppDialog: {
          props: ['modelValue'],
          emits: ['update:modelValue'],
          template: '<div v-if="modelValue"><slot/><slot name="footer"/></div>',
        },
      },
    },
  })
  wrappers.push(wrapper)
  return wrapper
}
beforeEach(() => {
  vi.clearAllMocks()
  mocks.load.mockReset().mockResolvedValue(rows)
  mocks.copy.mockReset().mockResolvedValue(true)
})
afterEach(() => {
  wrappers.splice(0).forEach((wrapper) => wrapper.unmount())
})
describe('公共色号查色弹窗', () => {
  it('关闭时不加载；打开后展示参考色样和HEX派生的RGB', async () => {
    const wrapper = render(false)
    expect(loadColorReferences).not.toHaveBeenCalled()
    await wrapper.setProps({ modelValue: true })
    await flushPromises()
    expect(loadColorReferences).toHaveBeenCalledTimes(1)
    expect(wrapper.get('.reference-detail').text()).toContain('RAL 9011')
    expect(wrapper.get('.reference-detail').text()).toContain('41, 44, 47')
    expect(wrapper.get('.reference-large-swatch').attributes('style')).toContain('rgb(41, 44, 47)')
    expect(wrapper.text()).toContain('屏幕参考色，以实物签样为准')
  })
  it('裸186展示C/U，完整色号自动选色卡，删除后缀恢复C/U候选', async () => {
    const wrapper = render()
    await flushPromises()
    const input = wrapper.get('input[aria-label="搜索色号"]')
    await input.setValue('186')
    await flushPromises()
    expect(wrapper.findAll('.reference-choice')).toHaveLength(2)
    await wrapper.findAll('.reference-choice')[1].trigger('click')
    expect(wrapper.get('.reference-detail h3').text()).toBe('PANTONE 186 U')
    await input.setValue('pms 186 c')
    await flushPromises()
    expect(wrapper.findAll('.reference-choice')).toHaveLength(1)
    expect(wrapper.get('.reference-detail h3').text()).toBe('PANTONE 186 C')
    await input.setValue('186')
    await flushPromises()
    expect(wrapper.findAll('.reference-choice')).toHaveLength(2)
  })
  it('查不到显示未收录，无色块及复制入口', async () => {
    const wrapper = render()
    await flushPromises()
    await wrapper.get('input[aria-label="搜索色号"]').setValue('unknown')
    expect(wrapper.text()).toContain('该色卡未收录匹配色号')
    expect(wrapper.find('.reference-detail').exists()).toBe(false)
    expect(wrapper.findAll('.reference-copy button')).toHaveLength(0)
  })
  it('复制当前选中的色号/HEX，失败给出手工复制提示', async () => {
    const wrapper = render()
    await flushPromises()
    const buttons = wrapper.findAll('.reference-copy button')
    await buttons[0].trigger('click')
    await flushPromises()
    expect(mocks.copy).toHaveBeenLastCalledWith('RAL 9011')
    expect(mocks.success).toHaveBeenCalled()
    mocks.copy.mockResolvedValueOnce(false)
    await buttons[1].trigger('click')
    await flushPromises()
    expect(mocks.copy).toHaveBeenLastCalledWith('#292C2F')
    expect(mocks.warning).toHaveBeenCalledWith('复制失败，请手动选择色号或色值复制')
  })
  it('加载失败能重试，关闭后旧请求不覆盖重开结果', async () => {
    mocks.load.mockRejectedValueOnce(new Error('chunk failed'))
    const wrapper = render()
    await flushPromises()
    expect(wrapper.text()).toContain('参考色卡加载失败')
    await wrapper
      .findAll('button')
      .find((button) => button.text() === '重新加载')!
      .trigger('click')
    await flushPromises()
    expect(wrapper.find('.reference-detail').exists()).toBe(true)
    let resolve!: (value: unknown) => void
    mocks.load.mockReturnValueOnce(
      new Promise((done) => {
        resolve = done
      })
    )
    await wrapper.setProps({ modelValue: false })
    await wrapper.setProps({ modelValue: true })
    await wrapper.setProps({ modelValue: false })
    await wrapper.setProps({ modelValue: true })
    await flushPromises()
    resolve([])
    await flushPromises()
    expect(wrapper.find('.reference-detail').exists()).toBe(true)
    expect(wrapper.text()).toContain('当前匹配 3 个')
  })
  it('超过12条时分页，翻页后预览跟随当前页，查询后返回第一页', async () => {
    mocks.load.mockResolvedValueOnce(
      Array.from({ length: 14 }, (_, i) => ({
        book: 'ral-classic',
        code: `RAL ${1000 + i}`,
        hex: '#FFFFFF',
      }))
    )
    const wrapper = render()
    await flushPromises()
    expect(wrapper.findAll('.reference-choice')).toHaveLength(12)
    await wrapper.get('.btn-next').trigger('click')
    await flushPromises()
    expect(wrapper.findAll('.reference-choice')).toHaveLength(2)
    expect(wrapper.get('.reference-detail h3').text()).toBe('RAL 1012')
    await wrapper.get('input[aria-label="搜索色号"]').setValue('RAL 1000')
    await flushPromises()
    expect(wrapper.get('.reference-detail h3').text()).toBe('RAL 1000')
  })
})
