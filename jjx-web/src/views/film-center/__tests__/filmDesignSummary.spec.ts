import { flushPromises, mount } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import Products from '../products/index.vue'
import FilmVersionDetail from '../components/FilmVersionDetail.vue'

vi.mock('vue-router', () => ({
  useRouter: () => ({ push: vi.fn() }),
  createRouter: () => ({ push: vi.fn(), replace: vi.fn(), beforeEach: vi.fn(), afterEach: vi.fn(), onError: vi.fn() }),
  createWebHistory: () => ({}),
}))
const api = vi.hoisted(() => ({ list: vi.fn(), ledger: vi.fn(), versions: vi.fn(), detail: vi.fn(), render: vi.fn(), revoke: vi.fn() }))
vi.mock('@/components/product/productFilePreviewUtils', () => ({ renderFile: api.render }))
vi.mock('@/api/product', async (importOriginal) => ({ ...(await importOriginal<typeof import('@/api/product')>()), listProductPage: api.list }))
vi.mock('@/api/product/film', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/product/film')>()
  return { ...actual,
    filmModelApi: { ...actual.filmModelApi, productFilmLedger: api.ledger, inkHistory: vi.fn().mockResolvedValue({ data: [] }), archivedProductIds: vi.fn().mockResolvedValue({ data: [] }) },
    filmVersionApi: { ...actual.filmVersionApi, versions: api.versions, detail: api.detail, publishPrecheck: vi.fn().mockResolvedValue({ data: { publishable: false } }) },
  }
})
const viewer = { name: 'ElImageViewer', props: ['urlList'], template: '<div class="test-viewer"><slot /></div>' }
const wrappers: ReturnType<typeof mount>[] = []
async function page() {
  const wrapper = mount(Products, { global: { plugins: [createPinia()], stubs: {
    ElImageViewer: viewer,
    AppDialog: { props: ['modelValue'], template: '<section v-if="modelValue"><slot /><slot name="footer" /></section>' },
    ElDialog: { props: ['modelValue'], template: '<section v-if="modelValue"><slot /></section>' },
    ElDrawer: { props: ['modelValue'], template: '<section v-if="modelValue"><slot /></section>' },
  } } })
  wrappers.push(wrapper)
  await flushPromises()
  return wrapper
}
function entry(wrapper: ReturnType<typeof mount>) {
  return wrapper.get('.film-summary').findAll('button').find((item) => item.text() === '查看设计图')!
}
async function selectVersion(wrapper: ReturnType<typeof mount>, id: number) {
  const state = (wrapper.vm as any).$.setupState
  state.selectedVersionId = id
  await state.onVersionChange()
  await flushPromises()
}
function versionData(id: number, imageId: number | null) {
  return { data: { version: { versionId: id, versionNo: id === 11 ? 3 : 1, status: id === 11 ? 'DRAFT' : 'SUPERSEDED' }, content: { sourceFilm: { designFileId: imageId }, styles: [] } } }
}
beforeEach(() => {
  vi.clearAllMocks()
  vi.stubGlobal('URL', Object.assign(class extends URL {}, { revokeObjectURL: api.revoke }))
  api.list.mockResolvedValue({ data: { records: [{ productId: 1, productCode: 'GF-001-MEOO', productName: '面板' }], total: 1 } })
  api.ledger.mockResolvedValue({ data: {
    product: { productId: 1, productCode: 'GF-001-MEOO', productName: '面板' }, hasArchive: true, filmNo: 'PF-001',
    currentVersion: { versionId: 10, versionNo: 2, status: 'PUBLISHED', designFileId: 101 }, draftVersion: { versionId: 11, versionNo: 3 }, styles: [], summary: { styleCount: 0 },
  } })
  api.versions.mockResolvedValue({ data: { records: [
    { versionId: 10, versionNo: 2, status: 'PUBLISHED', publishedTime: '2026-12-23T10:00:00.578' },
    { versionId: 9, versionNo: 1, status: 'SUPERSEDED', publishedTime: '2026-12-20 09:00:00' },
    { versionId: 11, versionNo: 3, status: 'DRAFT', updateTime: '2026-12-23T11:00:00.120' },
  ] } })
  api.detail.mockImplementation((_p, id) => Promise.resolve(versionData(id, id === 11 ? 303 : 202)))
  api.render.mockImplementation(({ id }) => Promise.resolve([{ url: `blob:design-${id}`, width: 1600, height: 400 }]))
})
afterEach(() => { wrappers.splice(0).forEach((w) => w.unmount()); vi.unstubAllGlobals() })

describe('产品菲林两行摘要与所选版本设计图（dev-20261223-013）', () => {
  it('基本信息显示产品/菲林/版本时间，默认不展示大图也不读取附件', async () => {
    const wrapper = await page()
    const summary = wrapper.get('.film-summary')
    expect(summary.get('.film-summary-identity').text()).toContain('GF-001-MEOO')
    expect(summary.get('.film-summary-identity').text()).toContain('PF-001')
    expect(summary.get('.film-summary-version').text()).toContain('发布时间 2026-12-23 10:00:00')
    expect(wrapper.find('.version-design-image').exists()).toBe(false)
    expect(api.render).not.toHaveBeenCalled()
    await entry(wrapper).trigger('click')
    await flushPromises()
    expect(api.render).toHaveBeenCalledWith({ id: 101, kind: 'image' })
    expect(wrapper.findComponent(viewer).props('urlList')).toEqual(['blob:design-101'])
  })

  it('历史/草稿用各自快照设计图与时间，并去掉嵌入详情的重复头卡', async () => {
    const wrapper = await page()
    await selectVersion(wrapper, 9)
    expect(wrapper.get('.film-summary').text()).toContain('2026-12-20 09:00:00')
    expect(wrapper.findComponent(FilmVersionDetail).props()).toMatchObject({ showMeta: false, showDesign: false })
    await entry(wrapper).trigger('click')
    await flushPromises()
    expect(api.render).toHaveBeenLastCalledWith({ id: 202, kind: 'image' })
    await selectVersion(wrapper, 11)
    expect(wrapper.findComponent(viewer).exists()).toBe(false)
    expect(wrapper.get('.film-summary').text()).toContain('未发布 · 最近保存 2026-12-23 11:00:00')
    expect(wrapper.get('.film-summary').text()).not.toContain('发布时间')
    await entry(wrapper).trigger('click')
    await flushPromises()
    expect(api.render).toHaveBeenLastCalledWith({ id: 303, kind: 'image' })
    expect(wrapper.findComponent(viewer).props('urlList')).toEqual(['blob:design-303'])
  })

  it('历史版缺图或详情失败都不回退当前设计图', async () => {
    const wrapper = await page()
    api.detail.mockResolvedValueOnce(versionData(9, null))
    await selectVersion(wrapper, 9)
    expect(wrapper.get('.film-summary').text()).toContain('暂无设计图')
    expect(entry(wrapper)).toBeUndefined()
    api.detail.mockRejectedValueOnce(new Error('历史版读取失败'))
    await selectVersion(wrapper, 11)
    expect(wrapper.get('.film-summary').text()).toContain('设计图暂不可用')
    expect(entry(wrapper)).toBeUndefined()
    expect(api.render).not.toHaveBeenCalled()
  })

  it('切换产品立即关闭预览并等待新台账，不保留旧产品图片入口', async () => {
    const wrapper = await page()
    await entry(wrapper).trigger('click')
    await flushPromises()
    let resolve!: (value: unknown) => void
    api.ledger.mockReturnValueOnce(new Promise((done) => { resolve = done }))
    const state = (wrapper.vm as any).$.setupState
    const selection = state.selectProduct(2)
    await flushPromises()
    expect(wrapper.findComponent(viewer).exists()).toBe(false)
    expect(entry(wrapper)).toBeUndefined()
    resolve({ data: { product: { productId: 2, productCode: 'GF-002', productName: '新产品' }, hasArchive: false, styles: [], summary: { styleCount: 0 } } })
    await selection
    await flushPromises()
    expect(wrapper.findComponent(viewer).exists()).toBe(false)
  })

  it('快速切版本，迟到详情不恢复旧版图片入口', async () => {
    const wrapper = await page()
    let resolve!: (value: unknown) => void
    api.detail.mockReturnValueOnce(new Promise((done) => { resolve = done }))
    const oldSelection = selectVersion(wrapper, 9)
    await flushPromises()
    await selectVersion(wrapper, 11)
    resolve(versionData(9, 999))
    await oldSelection
    await entry(wrapper).trigger('click')
    await flushPromises()
    expect(api.render).toHaveBeenLastCalledWith({ id: 303, kind: 'image' })
  })
})
