import { mount, flushPromises } from '@vue/test-utils'
import { afterEach, expect, it, vi } from 'vitest'
import Preview from '../FilmStylePreview.vue'
const api = vi.hoisted(() => ({ detail: vi.fn() }))
vi.mock('@/api/product/film', () => ({ filmModelApi: { styleDetail: api.detail } }))
vi.mock('@/api/system/attachment', () => ({
  attachmentApi: { downloadUrl: (id: number) => `/files/${id}` },
}))
const wrappers: any[] = []
afterEach(() => {
  wrappers.splice(0).forEach((w) => w.unmount())
  vi.clearAllMocks()
})
function setup(props: any) {
  const w = mount(Preview, {
    props,
    global: {
      stubs: { ElImage: { props: ['src', 'fit'], template: '<img :src="src" :data-fit="fit" />' } },
    },
  })
  wrappers.push(w)
  return w
}
it('完整缩放显示，冻结行只读版本图片，缺图不拿当前图片冒充', async () => {
  const w = setup({
    styleId: 1,
    frozen: true,
    snapshot: '{"styles":[{"styleId":1,"imageFileId":5}]}',
  })
  await flushPromises()
  expect(w.find('img').attributes('src')).toBe('/files/5')
  expect(w.find('img').attributes('data-fit')).toBe('contain')
  await w.setProps({ snapshot: '{"styles":[{"styleId":1}]}' })
  await flushPromises()
  expect(w.find('img').exists()).toBe(false)
  expect(api.detail).not.toHaveBeenCalled()
})
it('同一样式复用只读请求，换行后的迟到响应不覆盖新图片', async () => {
  let resolve!: (value: any) => void
  api.detail.mockImplementationOnce(
    () =>
      new Promise((done) => {
        resolve = done
      })
  )
  const a = setup({ styleId: 12 })
  const b = setup({ styleId: 12 })
  await flushPromises()
  expect(api.detail).toHaveBeenCalledTimes(1)
  await a.setProps({ styleId: 13, imageFileId: 8 })
  resolve({ data: { imageFileId: 7 } })
  await flushPromises()
  expect(a.find('img').attributes('src')).toBe('/files/8')
  expect(b.find('img').attributes('src')).toBe('/files/7')
})
it('已知空图无需再查详情，未关联有明确占位', async () => {
  const w = setup({ styleId: 3, imageFileId: null })
  await flushPromises()
  expect(api.detail).not.toHaveBeenCalled()
  await w.setProps({ styleId: undefined, imageFileId: undefined })
  expect(w.text()).toContain('未关联')
})
