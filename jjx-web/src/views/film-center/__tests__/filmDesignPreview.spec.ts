import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import FilmDesignPreviewButton from '../components/FilmDesignPreviewButton.vue'

const api = vi.hoisted(() => ({ render: vi.fn(), revoke: vi.fn() }))
vi.mock('@/components/product/productFilePreviewUtils', () => ({ renderFile: api.render }))
const viewer = { name: 'ElImageViewer', props: ['urlList'], emits: ['close'], template: '<div class="test-viewer"><slot /></div>' }
const wrappers: ReturnType<typeof mount>[] = []
function page(props = {}) {
  const wrapper = mount(FilmDesignPreviewButton, {
    props: { fileId: 101, contextKey: 'product-1:version-1', title: 'P-1 · V1 · 设计图', ...props },
    global: { stubs: { ElImageViewer: viewer } },
  })
  wrappers.push(wrapper)
  return wrapper
}
function button(wrapper: ReturnType<typeof mount>, label: string) {
  return wrapper.findAll('button').find((item) => item.text() === label)!
}
function deferred<T>() {
  let resolve!: (value: T) => void
  const promise = new Promise<T>((done) => { resolve = done })
  return { promise, resolve }
}
beforeEach(() => {
  vi.clearAllMocks()
  vi.stubGlobal('URL', Object.assign(class extends URL {}, { revokeObjectURL: api.revoke }))
  api.render.mockResolvedValue([{ url: 'blob:design-101', width: 400, height: 2000 }])
})
afterEach(() => { wrappers.splice(0).forEach((w) => w.unmount()); vi.unstubAllGlobals() })

describe('版本设计图按需预览（dev-20261223-013）', () => {
  it('默认无常驻图片和下载；点击后公共查看器接收完整原图', async () => {
    const wrapper = page()
    expect(wrapper.find('img').exists()).toBe(false)
    expect(wrapper.findComponent(viewer).exists()).toBe(false)
    expect(api.render).not.toHaveBeenCalled()
    await button(wrapper, '查看设计图').trigger('click')
    await flushPromises()
    expect(api.render).toHaveBeenCalledWith({ id: 101, kind: 'image' })
    expect(wrapper.findComponent(viewer).props('urlList')).toEqual(['blob:design-101'])
    expect(wrapper.findComponent(viewer).text()).toContain('P-1 · V1 · 设计图')
    wrapper.findComponent(viewer).vm.$emit('close')
    await flushPromises()
    expect(wrapper.findComponent(viewer).exists()).toBe(false)
    expect(api.revoke).toHaveBeenCalledWith('blob:design-101')
  })

  it.each([
    [{ fileId: null }, '暂无设计图'],
    [{ fileId: 0 }, '暂无设计图'],
    [{ pending: true }, '设计图加载中'],
    [{ unavailable: true }, '设计图暂不可用'],
  ])('缺图或上下文尚未可用时不打开空预览：%j', (props, text) => {
    const wrapper = page(props)
    expect(wrapper.text()).toContain(text)
    expect(wrapper.find('button').exists()).toBe(false)
    expect(api.render).not.toHaveBeenCalled()
  })

  it('加载失败明确提示，重试重新读取同一版本文件', async () => {
    api.render.mockRejectedValueOnce(new Error('network failed'))
    const wrapper = page()
    await button(wrapper, '查看设计图').trigger('click')
    await flushPromises()
    expect(wrapper.get('[role="alert"]').text()).toContain('设计图加载失败')
    expect(wrapper.findComponent(viewer).exists()).toBe(false)
    await button(wrapper, '重试').trigger('click')
    await flushPromises()
    expect(api.render).toHaveBeenCalledTimes(2)
    expect(wrapper.findComponent(viewer).props('urlList')).toEqual(['blob:design-101'])
    expect(wrapper.find('[role="alert"]').exists()).toBe(false)
  })

  it('切换版本即关闭旧图；迟到请求不重新打开旧预览并释放资源', async () => {
    const old = deferred<{ url: string; width: number; height: number }[]>()
    api.render.mockReturnValueOnce(old.promise)
    const wrapper = page()
    await button(wrapper, '查看设计图').trigger('click')
    await wrapper.setProps({ fileId: 202, contextKey: 'product-1:version-2', title: 'P-1 · V2 · 设计图' })
    api.render.mockResolvedValueOnce([{ url: 'blob:design-202', width: 2400, height: 100 }])
    await button(wrapper, '查看设计图').trigger('click')
    await flushPromises()
    old.resolve([{ url: 'blob:old-101', width: 400, height: 2000 }])
    await flushPromises()
    expect(wrapper.findComponent(viewer).props('urlList')).toEqual(['blob:design-202'])
    expect(wrapper.findComponent(viewer).text()).toContain('P-1 · V2 · 设计图')
    expect(api.revoke).toHaveBeenCalledWith('blob:old-101')
    await wrapper.setProps({ contextKey: 'product-2:version-2' })
    expect(wrapper.findComponent(viewer).exists()).toBe(false)
    expect(api.revoke).toHaveBeenCalledWith('blob:design-202')
  })

  it('组件卸载后迟到的图片只释放，不打开查看器', async () => {
    const old = deferred<{ url: string; width: number; height: number }[]>()
    api.render.mockReturnValueOnce(old.promise)
    const wrapper = page()
    await button(wrapper, '查看设计图').trigger('click')
    wrapper.unmount()
    wrappers.splice(wrappers.indexOf(wrapper), 1)
    old.resolve([{ url: 'blob:unmounted', width: 10, height: 10 }])
    await flushPromises()
    expect(api.revoke).toHaveBeenCalledWith('blob:unmounted')
  })
})
