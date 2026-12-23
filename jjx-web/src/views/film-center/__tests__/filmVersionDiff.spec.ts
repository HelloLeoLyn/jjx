import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import FilmVersionDetail from '../components/FilmVersionDetail.vue'
import { diffFilmVersionStyles } from '../components/filmVersionDiff'
import type { FilmVersionDetailData, FilmVersionStyle } from '../components/filmVersionDiff'
import Products from '../products/index.vue'
import { createPinia } from 'pinia'

vi.mock('vue-router', () => ({
  useRouter: () => ({ push: vi.fn() }),
  createRouter: () => ({ push: vi.fn(), replace: vi.fn(), beforeEach: vi.fn(), afterEach: vi.fn(), onError: vi.fn() }),
  createWebHistory: () => ({}),
}))

const api = vi.hoisted(() => ({
  listProductPage: vi.fn(),
  productFilmLedger: vi.fn(),
  versions: vi.fn(),
  versionDetail: vi.fn(),
}))
vi.mock('@/api/product', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/api/product')>()),
  listProductPage: api.listProductPage,
}))
vi.mock('@/api/product/film', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/product/film')>()
  return {
    ...actual,
    filmVersionApi: { ...actual.filmVersionApi, versions: api.versions, detail: api.versionDetail },
    filmModelApi: {
      ...actual.filmModelApi,
      productFilmLedger: api.productFilmLedger,
      inkHistory: vi.fn().mockResolvedValue({ data: [] }),
      archivedProductIds: vi.fn().mockResolvedValue({ data: [] }),
    },
  }
})

const global = {
  stubs: {
    AppDialog: {
      props: ['modelValue', 'title'],
      template: '<section v-if="modelValue" :aria-label="title"><slot /><slot name="footer" /></section>',
    },
    ElDrawer: { props: ['modelValue'], template: '<section v-if="modelValue"><slot /></section>' },
    ElDialog: { props: ['modelValue'], template: '<section v-if="modelValue"><slot /></section>' },
  },
}

function style(styleId: number, styleNo: string, patch: Partial<FilmVersionStyle> = {}): FilmVersionStyle {
  return {
    styleId, styleNo, name: `名称${styleId}`, colorNo: `900${styleId}`,
    printSide: '丝印', finish: '哑光', mesh: 300, imageFileId: null,
    ...patch,
  }
}

const previousV1: { versionNo: number; styles: FilmVersionStyle[] } = {
  versionNo: 1,
  styles: [
    style(1, 'ST-1', { name: '覆黑', colorNo: '9000', mesh: 280 }),
    style(2, 'ST-2', { name: '烫金', colorNo: '9002' }),
    style(4, 'ST-4', { name: '击凸', colorNo: '9004', printSide: '烫金' }),
  ],
}

const currentV2: FilmVersionDetailData = {
  versionId: 12,
  versionNo: 2,
  status: 'PUBLISHED',
  publishedBy: 'zhangsan',
  publishedTime: '2026-12-08 10:00:00',
  styles: [
    style(1, 'ST-1', { name: '覆黑', colorNo: '9001', mesh: 300, imageFileId: 101 }),
    style(2, 'ST-2', { name: '烫金', colorNo: '9002' }),
    style(3, 'ST-3', { name: '压纹', colorNo: '9010' }),
  ],
}

async function mountDetail(
  detail: FilmVersionDetailData = currentV2,
  options: { previous?: { versionNo: number; styles: FilmVersionStyle[] } | null; compareState?: 'first' | 'ready' | 'unavailable' } = {},
) {
  const wrapper = mount(FilmVersionDetail as never, {
    props: { detail, previous: null, compareState: 'first', ...options },
  })
  await flushPromises()
  return wrapper
}

describe('版本差异比对（dev-20261208-147）', () => {
  it('按 styleId 分成新增/变更/移除三组，变更只保留差异字段', () => {
    const diff = diffFilmVersionStyles(previousV1.styles, currentV2.styles)

    expect(diff.added.map((row) => row.styleId)).toEqual([3])
    expect(diff.removed.map((row) => row.styleId)).toEqual([4])
    expect(diff.changed).toHaveLength(1)
    const changed = diff.changed[0]
    expect(changed.styleNo).toBe('ST-1')
    expect(changed.changes.map((change) => change.field)).toEqual(['colorNo', 'mesh', 'imageFileId'])
    expect(changed.changes[0]).toMatchObject({ label: '色号', before: '9000', after: '9001' })
    expect(changed.changes[1]).toMatchObject({ label: '目数', before: '280', after: '300' })
    expect(changed.changes[2]).toMatchObject({
      label: '图片', before: '无图', after: '#101', beforeImageFileId: null, afterImageFileId: 101,
    })
  })

  it('空字符串、null 与 0 图片视为没有变化', () => {
    const before = [style(1, 'ST-1', { name: null, finish: ' 哑光 ', mesh: null, imageFileId: 0 })]
    const after = [style(1, 'ST-1', { name: '', finish: '哑光', mesh: undefined, imageFileId: null })]

    expect(diffFilmVersionStyles(before, after).changed).toHaveLength(0)
  })

  it('非首版头部显示版本号/状态/行数/发布人/发布时间与三组对比', async () => {
    const wrapper = await mountDetail(currentV2, { previous: previousV1, compareState: 'ready' })
    const text = wrapper.text()

    expect(text).toContain('V2')
    expect(text).toContain('已发布')
    expect(text).toContain('zhangsan')
    expect(text).toContain('2026-12-08 10:00:00')
    expect(text).toContain('相对上一版本 V1 的变化')
    expect(text).toContain('新增 1 行')
    expect(text).toContain('变更 1 行')
    expect(text).toContain('移除 1 行')

    expect(wrapper.find('[data-group="added"]').text()).toContain('ST-3')
    expect(wrapper.find('[data-group="changed"]').text()).toContain('ST-1')
    expect(wrapper.find('[data-group="changed"]').text()).not.toContain('ST-2')
    const changedText = wrapper.findAll('.change-item').map((item) => item.text().replace(/\s+/g, '')).join(' ')
    expect(changedText).toContain('色号9000→9001')
    expect(changedText).toContain('目数280→300')
    expect(changedText).toContain('图片无图→')
    expect(wrapper.findAll('.change-thumb')).toHaveLength(1)
    expect(wrapper.find('[data-group="removed"]').text()).toContain('ST-4')
    expect(wrapper.find('[data-group="removed"]').text()).toContain('已移除/已作废')
    wrapper.unmount()
  })

  it('首版提示无对比，仍显示本版行清单', async () => {
    const first: FilmVersionDetailData = { ...currentV2, versionNo: 1, publishedBy: null, publishedTime: null }
    const wrapper = await mountDetail(first)

    expect(wrapper.text()).toContain('首版，无对比')
    expect(wrapper.text()).toContain('无（首版）')
    expect(wrapper.text()).toContain('本版行清单（3 行）')
    expect(wrapper.findAll('.compare-group')).toHaveLength(0)
    wrapper.unmount()
  })

  it('取不到上一版内容时降级为仅显示本版内容', async () => {
    const wrapper = await mountDetail(currentV2, { compareState: 'unavailable' })

    expect(wrapper.text()).toContain('仅显示本版内容')
    expect(wrapper.text()).toContain('未取到上一版本内容')
    expect(wrapper.text()).toContain('本版行清单（3 行）')
    expect(wrapper.findAll('.compare-group')).toHaveLength(0)
    wrapper.unmount()
  })

  it('草稿显示草稿与未发布', async () => {
    const draft: FilmVersionDetailData = { ...currentV2, versionNo: 3, status: 'DRAFT', publishedBy: null, publishedTime: null }
    const wrapper = await mountDetail(draft)

    expect(wrapper.text()).toContain('草稿')
    expect(wrapper.text()).toContain('未发布')
    expect(wrapper.text()).not.toContain('已发布')
    wrapper.unmount()
  })
})

function ledgerStyle(styleId: number, styleNo: string, versionNo: number) {
  return {
    styleId, styleNo, name: `名称${styleId}`, colorNo: `900${styleId}`, inkNo: null,
    printSide: '丝印', finish: '哑光', mesh: 300, status: 'ACTIVE', imageFileId: null,
    effectiveVersionId: 10 + versionNo, effectiveVersionNo: versionNo, availableCopyCount: 0, availablePlateCount: 0,
  }
}

function ledger() {
  return {
    product: { productId: 1, productCode: 'P-1', productName: '抽屉盒' },
    hasArchive: true, filmNo: 'FL-1', master: { masterId: 1, revision: 4 },
    currentVersion: { versionId: 13, versionNo: 3, status: 'PUBLISHED' },
    draftVersion: null,
    styles: [ledgerStyle(1, 'ST-1', 2), ledgerStyle(2, 'ST-2', 2)],
    summary: { styleCount: 2, availableCopyCount: 0, availablePlateCount: 0 },
  }
}

function detailPayload(versionId: number) {
  if (versionId === 12) {
    return {
      master: { masterId: 1, productId: 1, revision: 4 },
      version: { versionId: 12, versionNo: 2, status: 'PUBLISHED', revision: 2 },
      content: { styles: currentV2.styles },
    }
  }
  return {
    master: { masterId: 1, productId: 1, revision: 4 },
    version: { versionId: 11, versionNo: 1, status: 'SUPERSEDED', revision: 1 },
    content: { styles: previousV1.styles },
  }
}

beforeEach(() => {
  vi.clearAllMocks()
  api.listProductPage.mockResolvedValue({ data: { records: [{ productId: 1, productCode: 'P-1', productName: '抽屉盒' }] } })
  api.productFilmLedger.mockResolvedValue({ data: ledger() })
  api.versions.mockResolvedValue({ data: { records: [
    { versionId: 13, versionNo: 3, status: 'PUBLISHED', styleCount: 2, publishedBy: 'wangwu', publishedTime: '2026-12-10 10:00:00' },
    { versionId: 12, versionNo: 2, status: 'SUPERSEDED', styleCount: 3, publishedBy: 'lisi', publishedTime: '2026-12-08 11:00:00' },
    { versionId: 11, versionNo: 1, status: 'SUPERSEDED', styleCount: 3, publishedBy: 'zhangsan', publishedTime: '2026-12-01 09:00:00' },
  ] } })
  api.versionDetail.mockImplementation((_productId: number, versionId: number) => Promise.resolve({ data: detailPayload(versionId) }))
})

async function page() {
  const wrapper = mount(Products as never, { global: { ...global, plugins: [createPinia()] } })
  await flushPromises()
  return wrapper
}

async function selectVersion(wrapper: ReturnType<typeof mount>, versionId: number) {
  const state = (wrapper.vm as any).$.setupState
  state.selectedVersionId = versionId
  await state.onVersionChange()
  await flushPromises()
}

describe('版本选择器接入（dev-20261208-147）', () => {
  it('选择非首版历史：详情按 version 块取值，并取上一版内容做对比', async () => {
    const wrapper = await page()
    await selectVersion(wrapper, 12)

    expect(api.versionDetail).toHaveBeenCalledWith(1, 12)
    expect(api.versionDetail).toHaveBeenCalledWith(1, 11)
    const text = wrapper.text()
    expect(text).toContain('已发布')
    expect(text).toContain('lisi')
    expect(text).toContain('2026-12-08 11:00:00')
    expect(text).toContain('相对上一版本 V1 的变化')
    expect(text).toContain('9000')
    expect(text).toContain('9001')
    expect(text).toContain('ST-3')
    expect(text).toContain('ST-4')
    expect(text).toContain('历史只读')
    wrapper.unmount()
  })

  it('选择首版历史：只取本版内容，提示首版无对比', async () => {
    const wrapper = await page()
    await selectVersion(wrapper, 11)

    expect(api.versionDetail).toHaveBeenCalledTimes(1)
    expect(api.versionDetail).toHaveBeenCalledWith(1, 11)
    expect(wrapper.text()).toContain('首版，无对比')
    wrapper.unmount()
  })

  it('上一版内容读取失败：降级提示仅显示本版内容', async () => {
    api.versionDetail.mockImplementation((_productId: number, versionId: number) => (versionId === 12
      ? Promise.resolve({ data: detailPayload(12) })
      : Promise.reject(new Error('上一版读取失败'))))
    const wrapper = await page()
    await selectVersion(wrapper, 12)

    expect(wrapper.text()).toContain('仅显示本版内容')
    expect(wrapper.text()).toContain('本版行清单（3 行）')
    expect(wrapper.findAll('.compare-group')).toHaveLength(0)
    wrapper.unmount()
  })
})

it('只修改印法要求或色版备注会列出差异，要求展示为标签文字', () => {
  const old = { styleId: 1, name: '覆黑', printSide: '丝印', finish: '哑光', printOptions: '{"direction":"正印","tags":["打底"]}' }
  const next = { ...old, finish: '注意套位', printOptions: '{"direction":"反印","tags":["打底","遮光"]}' }
  const result = diffFilmVersionStyles([old], [next])
  expect(result.changed[0].changes.map(change => change.label)).toEqual(['印法 / 工艺要求', '色版备注'])
  expect(result.changed[0].changes[0].after).toBe('反印 / 打底 / 遮光')
})
