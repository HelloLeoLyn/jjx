import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import Products from '../products/index.vue'
import { ElMessageBox } from 'element-plus'
import { useUserStore } from '@/store/modules/user'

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
  publishPrecheck: vi.fn(),
  publishDraft: vi.fn(),
}))

vi.mock('@/api/product', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/api/product')>()),
  listProductPage: api.listProductPage,
}))

vi.mock('@/api/product/film', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/product/film')>()
  return {
    ...actual,
    filmVersionApi: {
      ...actual.filmVersionApi,
      versions: api.versions,
      detail: api.versionDetail,
      publishPrecheck: api.publishPrecheck,
    },
    filmModelApi: {
      ...actual.filmModelApi,
      productFilmLedger: api.productFilmLedger,
      publishDraft: api.publishDraft,
    },
  }
})

function styleRow(styleId = 1, styleNo = 'GF-001-001', name = '覆黑') {
  return {
    styleId, styleNo, name, colorNo: '9001', inkNo: null, printSide: '丝印', printOptions: null,
    finish: '哑光', mesh: 300, status: 'ACTIVE', imageFileId: null,
    effectiveVersionId: 10, effectiveVersionNo: 1, availableCopyCount: 0, availablePlateCount: 0,
  }
}

function ledger(hasDraft = false) {
  return {
    product: { productId: 1, productCode: 'GF-001-MEOO', productName: 'GF-001-MEOO' },
    hasArchive: true, filmNo: 'PF-2612-001', master: { masterId: 1, revision: 1 },
    currentVersion: { versionId: 20, versionNo: 1, status: 'PUBLISHED', designFileId: null, publishedTime: '2026-12-23 10:00:00' },
    draftVersion: hasDraft ? { versionId: 21, versionNo: 2, revision: 7, updateTime: '2026-12-23 11:00:00', styleCount: 1 } : null,
    styles: [styleRow()],
    summary: { styleCount: 1, availableCopyCount: 0, availablePlateCount: 0 },
  }
}

function mountPage(permissions: string[] = []) {
  const pinia = createPinia()
  setActivePinia(pinia)
  useUserStore().setPermissions(permissions)
  const wrapper = mount(Products as never, { global: { plugins: [pinia] } })
  return {
    wrapper,
    state: (wrapper.vm as any).$.setupState,
  }
}

function button(wrapper: any, label: string) {
  return wrapper.findAll('button').find((item: any) => item.text() === label)
}

beforeEach(() => {
  vi.clearAllMocks()
  api.listProductPage.mockResolvedValue({
    data: { records: [{ productId: 1, productCode: 'GF-001-MEOO', productName: 'GF-001-MEOO' }], total: 25 },
  })
  api.productFilmLedger.mockResolvedValue({ data: ledger(false) })
  api.versions.mockResolvedValue({ data: { records: [
    { versionId: 20, versionNo: 1, status: 'PUBLISHED', publishedTime: '2026-12-23 10:00:00' },
  ] } })
  api.versionDetail.mockResolvedValue({ data: { version: { versionId: 20, versionNo: 1, status: 'PUBLISHED' }, content: { styles: [styleRow()] } } })
  api.publishPrecheck.mockResolvedValue({ data: { publishable: false, blockers: ['未开启'], revision: 7, summary: {} } })
  api.publishDraft.mockResolvedValue({ data: { versionNo: 2, changedRowCount: 1 } })
})

describe('产品菲林工作台任务 007', () => {
  it('产品列表默认每页10条、使用服务端total，搜索重置页码且同编码名称只显示一次', async () => {
    const { wrapper, state } = mountPage()
    await flushPromises()

    expect(api.listProductPage).toHaveBeenCalledWith({ pageNum: 1, pageSize: 10, keyword: undefined })
    expect(wrapper.text()).toContain('共 25 个')
    const itemText = wrapper.find('.product-item').text()
    expect(itemText.match(/GF-001-MEOO/g)).toHaveLength(1)

    state.productKeyword = 'GF-001'
    state.productPage = 3
    state.searchProducts()
    await flushPromises()
    expect(api.listProductPage).toHaveBeenLastCalledWith({ pageNum: 1, pageSize: 10, keyword: 'GF-001' })
    wrapper.unmount()
  })

  it('切换页码时保留已选产品，右侧仍显示同一产品', async () => {
    api.listProductPage.mockImplementation((params: any) => Promise.resolve({
      data: params.pageNum === 2
        ? { records: [{ productId: 2, productCode: 'GF-002-MEOL', productName: 'GF-002-MEOL' }], total: 25 }
        : { records: [{ productId: 1, productCode: 'GF-001-MEOO', productName: 'GF-001-MEOO' }], total: 25 },
    }))
    const { wrapper, state } = mountPage()
    await flushPromises()
    expect(state.selectedProductId).toBe(1)

    state.onProductPageChange(2)
    await flushPromises()
    expect(api.listProductPage).toHaveBeenLastCalledWith({ pageNum: 2, pageSize: 10, keyword: undefined })
    expect(state.selectedProductId).toBe(1)
    expect(api.productFilmLedger).toHaveBeenLastCalledWith(1)
    expect(state.ledger?.filmNo).toBe('PF-2612-001')
    expect(wrapper.text()).toContain('GF-001-001')
    wrapper.unmount()
  })

  it('历史版本详情失败时不回退当前表，保留失败态', async () => {
    api.versions.mockResolvedValue({ data: { records: [
      { versionId: 20, versionNo: 2, status: 'PUBLISHED', publishedTime: '2026-12-23 10:00:00' },
      { versionId: 10, versionNo: 1, status: 'SUPERSEDED', publishedTime: '2026-12-01 10:00:00' },
    ] } })
    api.productFilmLedger.mockResolvedValue({ data: ledger(false) })
    api.versionDetail.mockRejectedValueOnce(new Error('历史内容加载失败'))
    const { wrapper, state } = mountPage()
    await flushPromises()

    state.selectedVersionId = 10
    await state.onVersionChange()
    await flushPromises()

    expect(state.selectedVersionId).toBe(10)
    expect(state.versionDetail).toBeNull()
    expect(wrapper.text()).toContain('历史内容加载失败')
    expect(wrapper.find('.style-ledger-table').exists()).toBe(false)
    wrapper.unmount()
  })

  it('快速切换历史版本时迟到响应不会覆盖最后选择', async () => {
    api.versions.mockResolvedValue({ data: { records: [
      { versionId: 30, versionNo: 3, status: 'PUBLISHED', publishedTime: '2026-12-23 10:00:00' },
      { versionId: 20, versionNo: 2, status: 'SUPERSEDED', publishedTime: '2026-12-20 10:00:00' },
      { versionId: 10, versionNo: 1, status: 'SUPERSEDED', publishedTime: '2026-12-01 10:00:00' },
    ] } })
    const { wrapper, state } = mountPage()
    await flushPromises()
    api.versionDetail.mockReset()
    api.versionDetail.mockImplementation((_productId: number, versionId: number) => new Promise((resolve) => {
      setTimeout(() => resolve({ data: {
        version: { versionId, versionNo: versionId === 20 ? 2 : 1, status: 'SUPERSEDED' },
        content: { styles: [styleRow(1, versionId === 20 ? 'GF-001-002' : 'GF-001-001', versionId === 20 ? 'V2内容' : 'V1内容')] },
      } }), versionId === 20 ? 30 : 1)
    }))
    state.selectedVersionId = 20
    const first = state.onVersionChange()
    state.selectedVersionId = 10
    const second = state.onVersionChange()
    await Promise.all([first, second])
    await flushPromises()
    await new Promise((resolve) => setTimeout(resolve, 40))
    await flushPromises()

    expect(state.versionDetail?.versionId).toBe(10)
    expect(wrapper.text()).toContain('V1内容')
    expect(wrapper.text()).not.toContain('V2内容')
    wrapper.unmount()
  })

  it('发布按钮只在有权限且后端预检通过时显示', async () => {
    api.productFilmLedger.mockResolvedValue({ data: ledger(true) })
    api.versions.mockResolvedValue({ data: { records: [
      { versionId: 20, versionNo: 1, status: 'PUBLISHED', publishedTime: '2026-12-23 10:00:00' },
      { versionId: 21, versionNo: 2, status: 'DRAFT', updateTime: '2026-12-23 11:00:00' },
    ] } })
    api.publishPrecheck.mockResolvedValue({ data: {
      publishable: true, revision: 7, summary: { added: ['GF-001-002'], changed: ['GF-001-001'], removed: [] },
    } })

    const noPermission = mountPage([])
    await flushPromises()
    expect(button(noPermission.wrapper, '定版发布')).toBeUndefined()
    noPermission.wrapper.unmount()

    api.publishPrecheck.mockResolvedValueOnce({ data: { publishable: false, blockers: ['缺少设计图'], revision: 7, summary: {} } })
    const blocked = mountPage(['engineering:film:edit'])
    await flushPromises()
    expect(button(blocked.wrapper, '定版发布')).toBeUndefined()
    blocked.wrapper.unmount()
  })

  it('定版发布前确认新增修改摘要，并提交服务端预检的草稿修订号', async () => {
    api.productFilmLedger.mockResolvedValue({ data: ledger(true) })
    api.versions.mockResolvedValue({ data: { records: [
      { versionId: 20, versionNo: 1, status: 'PUBLISHED', publishedTime: '2026-12-23 10:00:00' },
      { versionId: 21, versionNo: 2, status: 'DRAFT', updateTime: '2026-12-23 11:00:00' },
    ] } })
    api.publishPrecheck.mockResolvedValue({ data: {
      publishable: true, revision: 7, summary: { added: ['GF-001-002'], changed: ['GF-001-001'], removed: [] },
    } })
    const confirm = vi.spyOn(ElMessageBox, 'confirm').mockResolvedValue('confirm' as any)
    const { wrapper } = mountPage(['engineering:film:edit'])
    await flushPromises()

    await button(wrapper, '定版发布')!.trigger('click')
    await flushPromises()
    expect(confirm).toHaveBeenCalledTimes(1)
    const message = String(confirm.mock.calls[0][0])
    expect(message).toContain('新增 1 行')
    expect(message).toContain('GF-001-002')
    expect(message).toContain('修改 1 行')
    expect(api.publishDraft).toHaveBeenCalledWith(1, { expectedRevision: 7 })
    confirm.mockRestore()
    wrapper.unmount()
  })
})
