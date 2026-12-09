import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import Trace from '../trace/index.vue'

const push = vi.hoisted(() => vi.fn())
vi.mock('vue-router', () => ({
  useRouter: () => ({ push }),
  createRouter: () => ({ push: vi.fn(), replace: vi.fn(), beforeEach: vi.fn(), afterEach: vi.fn(), onError: vi.fn() }),
  createWebHistory: () => ({}),
}))

const api = vi.hoisted(() => ({
  listProductPage: vi.fn(),
  productFilmLedger: vi.fn(),
  copies: vi.fn(),
  plates: vi.fn(),
  versions: vi.fn(),
  impositions: vi.fn(),
}))

vi.mock('@/api/product', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/api/product')>()),
  listProductPage: api.listProductPage,
}))
vi.mock('@/api/product/film', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/product/film')>()
  return {
    ...actual,
    filmModelApi: {
      ...actual.filmModelApi,
      productFilmLedger: api.productFilmLedger,
      copies: api.copies,
      plates: api.plates,
      impositions: api.impositions,
    },
    filmVersionApi: { ...actual.filmVersionApi, versions: api.versions },
  }
})

const global = {
  stubs: {
    ElTree: { props: ['data'], template: '<div class="trace-tree-stub">{{ JSON.stringify(data) }}</div>' },
  },
}

function stateOf(wrapper: any): any {
  return wrapper.vm.$.setupState
}

function flatten(nodes: any[]): any[] {
  return nodes.flatMap((node) => [node, ...flatten(node.children || [])])
}

const ledger = {
  hasArchive: true,
  product: { productId: 1, productCode: 'P-001', productName: '抽屉盒' },
  filmId: 1,
  filmNo: 'FL-1',
  currentVersion: { versionId: 12, versionNo: 6, status: 'PUBLISHED' },
  styles: [
    { styleId: 11, styleNo: 'ST-11', name: '覆黑', colorNo: 'PANTONE-1', effectiveVersionNo: 6 },
    { styleId: 12, styleNo: 'ST-12', name: '烫金', colorNo: 'PANTONE-2', effectiveVersionNo: 6 },
  ],
  summary: { styleCount: 2, availableCopyCount: 1, availablePlateCount: 1 },
}

const copyRow = {
  copyId: 5,
  copyNo: 'FC-2612-0001',
  status: 'AVAILABLE',
  filmId: 1,
  filmVersionId: 12,
  filmVersionNo: 6,
  requestNo: 'BR-1',
  revision: 1,
  createTime: '2026-12-08 10:00:00',
  createBy: '李四',
  issuedTime: '2026-12-08 10:30:00',
  issuedBy: '王五',
  receivedTime: '2026-12-08 11:00:00',
  receivedBy: '赵六',
  covers: [
    { styleId: 11, styleNo: 'ST-11', name: '覆黑', colorNo: 'PANTONE-1', productId: 1 },
    { styleId: 12, styleNo: 'ST-12', name: '烫金', colorNo: 'PANTONE-2', productId: 1 },
  ],
}

function plateRow(overrides: Record<string, unknown> = {}) {
  return {
    plateId: 9,
    plateNo: 'PL-2612-0001',
    frameId: 7,
    frameNo: 'F-7',
    stretchId: 33,
    position: '居中',
    status: 'RELEASED',
    sourcesJson: JSON.stringify([
      {
        model: 'FILM',
        copyId: 5,
        copyNo: 'FC-2612-0001',
        filmId: 1,
        filmNo: 'FL-1',
        filmVersionId: 12,
        filmVersionNo: 6,
        productId: 1,
        styles: [{ styleId: 11, styleNo: 'ST-11', name: '覆黑', colorNo: 'PANTONE-1', productId: 1 }],
      },
    ]),
    releasedBy: '张三',
    releasedTime: '2026-12-08 12:00:00',
    washedTime: null,
    revision: 2,
    createTime: '2026-12-08 11:00:00',
    ...overrides,
  }
}

beforeEach(() => {
  push.mockClear()
  api.listProductPage.mockReset().mockResolvedValue({
    data: { records: [{ productId: 1, productCode: 'P-001', productName: '抽屉盒' }] },
  })
  api.productFilmLedger.mockReset().mockResolvedValue({ data: ledger })
  api.copies.mockReset().mockResolvedValue({ data: { records: [copyRow], total: 1 } })
  // 拼版是补充链路（dev-20261208-160）：本用例只验单产品链，拼版返回空。
  api.impositions.mockReset().mockResolvedValue({ data: { records: [], total: 0 } })
  api.plates.mockReset().mockResolvedValue({ data: { records: [plateRow()], total: 1 } })
  api.versions.mockReset().mockResolvedValue({
    data: { records: [{ versionId: 12, versionNo: 6, status: 'PUBLISHED', styleCount: 2, publishedTime: '2026-12-08 09:00:00' }] },
  })
})

describe('追溯页用真实底片与网版组装链路', () => {
  it('按产品串起 产品→版本→色版行→底片→网版', async () => {
    const wrapper = mount(Trace, { global })
    await flushPromises()
    const state = stateOf(wrapper)
    const nodes = flatten(state.tree)
    const kinds = new Set(nodes.map((node) => node.kind))

    expect(kinds.has('product')).toBe(true)
    expect(kinds.has('version')).toBe(true)
    expect(kinds.has('style')).toBe(true)
    expect(kinds.has('copy')).toBe(true)
    expect(kinds.has('plate')).toBe(true)

    const copyNode = nodes.find((node) => node.kind === 'copy')
    expect(copyNode.label).toContain('FC-2612-0001')
    const plateNode = nodes.find((node) => node.kind === 'plate')
    expect(plateNode.refId).toBe(9)
    expect(plateNode.label).toContain('PL-2612-0001')
    expect(plateNode.label).toContain('已放行')
    const detail = (label: string) => copyNode.detail.find((item: any) => item.label === label)?.value
    expect(detail('申请（人/时间）')).toBe('2026-12-08 10:00:00 · 李四')
    expect(detail('出片（人/时间）')).toBe('2026-12-08 10:30:00 · 王五')
    expect(detail('回片（人/时间）')).toBe('2026-12-08 11:00:00 · 赵六')
    expect(wrapper.text()).toContain('版本')
    wrapper.unmount()
  })

  it('洗版后链路仍在，状态变化但来源底片与放行时间保留', async () => {
    api.plates.mockResolvedValue({
      data: { records: [plateRow({ status: 'WASHED', washedTime: '2026-12-08 13:00:00' })], total: 1 },
    })
    const wrapper = mount(Trace, { global })
    await flushPromises()
    const state = stateOf(wrapper)
    const plateNode = flatten(state.tree).find((node) => node.kind === 'plate')

    expect(plateNode.label).toContain('已洗版')
    const detail = (label: string) => plateNode.detail.find((item: any) => item.label === label)?.value
    expect(detail('放行时间')).toBe('2026-12-08 12:00:00')
    expect(detail('洗版时间')).toBe('2026-12-08 13:00:00')
    expect(detail('来源底片')).toContain('FC-2612-0001')
    expect(detail('实际覆盖色版')).toContain('ST-11')
    wrapper.unmount()
  })

  it('一块网版有多张来源底片时，追溯详情列出全部底片号与覆盖行', async () => {
    const multiSources = [
      ...JSON.parse(plateRow().sourcesJson),
      {
        model: 'FILM',
        copyId: 6,
        copyNo: 'FC-2612-0002',
        filmId: 2,
        filmNo: 'FL-2',
        filmVersionId: 13,
        filmVersionNo: 2,
        productId: 1,
        styles: [{ styleId: 12, styleNo: 'ST-12', name: '烫金', colorNo: 'PANTONE-2', productId: 1 }],
      },
    ]
    api.plates.mockResolvedValue({
      data: { records: [plateRow({ sourcesJson: JSON.stringify(multiSources) })], total: 1 },
    })
    const wrapper = mount(Trace, { global })
    await flushPromises()
    const plateNode = flatten(stateOf(wrapper).tree).find((node) => node.kind === 'plate')

    const detail = (label: string) => plateNode.detail.find((item: any) => item.label === label)?.value
    expect(detail('来源底片')).toContain('FC-2612-0001')
    expect(detail('来源底片')).toContain('FC-2612-0002')
    expect(detail('实际覆盖色版')).toContain('ST-11')
    expect(detail('实际覆盖色版')).toContain('ST-12')
    wrapper.unmount()
  })

  it('产品无菲林规范时显示空态而不是演示数据', async () => {
    api.productFilmLedger.mockResolvedValue({ data: { hasArchive: false, product: { productId: 1, productCode: 'P-001', productName: '抽屉盒' }, styles: [] } })
    api.copies.mockResolvedValue({ data: { records: [], total: 0 } })
    api.plates.mockResolvedValue({ data: { records: [], total: 0 } })
    const wrapper = mount(Trace, { global })
    await flushPromises()
    const state = stateOf(wrapper)

    expect(state.tree).toHaveLength(0)
    expect(wrapper.text()).toContain('该产品还没有菲林规范')
    expect(wrapper.text()).not.toContain('演示数据')
    wrapper.unmount()
  })
})
