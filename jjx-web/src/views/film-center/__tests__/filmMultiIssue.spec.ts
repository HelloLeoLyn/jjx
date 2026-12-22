import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { ElMessage } from 'element-plus'
import Copies from '../copies/index.vue'
import { filmCenterStore, resetFilmDemoData } from '../mock'

vi.mock('vue-router', () => ({
  useRoute: () => ({ path: '/film-center/copies', query: {} }),
  useRouter: () => ({ push: vi.fn() }),
  createRouter: () => ({ push: vi.fn(), replace: vi.fn(), beforeEach: vi.fn(), afterEach: vi.fn(), onError: vi.fn() }),
  createWebHistory: () => ({}),
}))

const api = vi.hoisted(() => ({
  listProductPage: vi.fn(),
  productFilmLedger: vi.fn(),
  archivedProductIds: vi.fn(),
  applyIssue: vi.fn(),
  copies: vi.fn(),
  plates: vi.fn(),
  copyEngineering: vi.fn(),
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
      archivedProductIds: api.archivedProductIds,
      applyIssue: api.applyIssue,
      copies: api.copies,
      plates: api.plates,
      copyEngineering: api.copyEngineering,
    },
  }
})

const global = {
  stubs: {
    ElDrawer: { props: ['modelValue'], template: '<div v-if="modelValue"><slot /></div>' },
    AppDialog: { props: ['modelValue', 'title'], template: '<section v-if="modelValue"><slot /><slot name="footer" /></section>' },
  },
}

function ledger(rows: any[]) {
  return {
    hasArchive: true,
    currentVersion: { versionId: 10, versionNo: 1, status: 'PUBLISHED' },
    styles: rows,
  }
}

function styleRow(styleId: number, status = 'ACTIVE') {
  return {
    styleId, styleNo: `ST-${styleId}`, name: `色版${styleId}`, colorNo: `90${styleId}`,
    status, effectiveVersionId: 10, effectiveVersionNo: 1,
  }
}

beforeEach(() => {
  vi.clearAllMocks()
  resetFilmDemoData()
  filmCenterStore.ui.focusProductId = 0
  api.listProductPage.mockResolvedValue({
    data: { records: [
      { productId: 1, productCode: 'P-1', productName: '抽屉盒' },
      { productId: 2, productCode: 'P-2', productName: '手提袋' },
    ] },
  })
  api.copies.mockResolvedValue({ data: { records: [], total: 0 } })
  api.plates.mockResolvedValue({ data: { records: [] } })
  api.archivedProductIds.mockResolvedValue({ data: [1, 2] })
  api.productFilmLedger.mockImplementation(async (productId: number) =>
    productId === 1
      ? { data: ledger([styleRow(11), styleRow(12), styleRow(13, 'DISABLED')]) }
      : { data: ledger([styleRow(21)]) })
  api.applyIssue.mockResolvedValue({ data: { requestId: 7, requestNo: 'BR-1', copyIds: [99], styleCount: 2 } })
})

async function page() {
  const wrapper = mount(Copies as never, { global })
  await flushPromises()
  return { wrapper, state: (wrapper.vm as any).$.setupState }
}

describe('出片申请只生成待出片记录（dev-20261209-013）', () => {
  it('单产品全选自动使用档案设计图，提交不带上传图', async () => {
    const { wrapper, state } = await page()
    await state.openIssue()
    await flushPromises()
    state.issueProductIds = [1]
    await state.onIssueProductsChange()
    await flushPromises()

    expect(state.issueGroups).toHaveLength(1)
    expect(state.issueGroups[0].rows.map((row: any) => row.styleId)).toEqual([11, 12])
    expect(state.issueSelected[1]).toEqual([11, 12])
    expect(state.issueDesignAuto).toBe(true)

    await state.submitIssue()
    await flushPromises()
    expect(api.applyIssue).toHaveBeenCalledTimes(1)
    const body = api.applyIssue.mock.calls[0][0] as FormData
    expect(JSON.parse(String(body.get('command')))).toMatchObject({
      products: [{ productId: 1, styleIds: [11, 12] }], quantity: 1, unit: '张',
    })
    expect(body.get('design')).toBeNull()
    wrapper.unmount()
  })

  it('单产品部分选必须上传，未上传被拒；上传后底片图随命令提交', async () => {
    const { wrapper, state } = await page()
    await state.openIssue()
    await flushPromises()
    state.issueProductIds = [1]
    await state.onIssueProductsChange()
    await flushPromises()
    state.issueSelected[1] = [11]
    expect(state.issueDesignAuto).toBe(false)

    const warning = vi.spyOn(ElMessage, 'warning')
    await state.submitIssue()
    expect(warning).toHaveBeenCalledWith('请上传本次出片的底片图')
    expect(api.applyIssue).not.toHaveBeenCalled()

    state.issueDesignImage = 'data:image/png;base64,AAAA'
    await state.submitIssue()
    await flushPromises()
    const body = api.applyIssue.mock.calls[0][0] as FormData
    expect(body.get('design')).toBeInstanceOf(File)
    warning.mockRestore()
    wrapper.unmount()
  })

  it('多产品必须上传，命令按产品分别带色版行', async () => {
    const { wrapper, state } = await page()
    await state.openIssue()
    await flushPromises()
    state.issueProductIds = [1, 2]
    await state.onIssueProductsChange()
    await flushPromises()

    expect(state.issueGroups).toHaveLength(2)
    expect(state.issueDesignAuto).toBe(false)
    state.issueDesignImage = 'data:image/png;base64,AAAA'
    await state.submitIssue()
    await flushPromises()
    const command = JSON.parse(String((api.applyIssue.mock.calls[0][0] as FormData).get('command')))
    expect(command.products).toEqual([
      { productId: 1, styleIds: [11, 12] },
      { productId: 2, styleIds: [21] },
    ])
    wrapper.unmount()
  })
})
