import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { ElMessage } from 'element-plus'
import { createPinia } from 'pinia'
import Products from '../products/index.vue'
import { resetFilmDemoData } from '../mock'

/**
 * 新建菲林按产品拦截已建档（任务码 dev-20261208-134）。
 * 候选过滤来自后端一次批量查询；强制带入已建档产品要立即提示且不能提交；后端 409 只提示一条。
 */

vi.mock('vue-router', () => ({
  useRouter: () => ({ push: vi.fn() }),
  createRouter: () => ({ push: vi.fn(), replace: vi.fn(), beforeEach: vi.fn(), afterEach: vi.fn(), onError: vi.fn() }),
  createWebHistory: () => ({}),
}))

const api = vi.hoisted(() => ({
  listProductPage: vi.fn(),
  archivedProductIds: vi.fn(),
  createProductArchive: vi.fn(),
  inkHistory: vi.fn(),
  productFilmLedger: vi.fn(),
}))
vi.mock('@/api/product', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/api/product')>()),
  listProductPage: api.listProductPage,
}))
vi.mock('@/api/product/film', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/product/film')>()
  return { ...actual, filmModelApi: { ...actual.filmModelApi, ...api } }
})

const IMAGE = 'data:image/png;base64,AAAA'
const ARCHIVED_MESSAGE = '该产品已建立菲林规范，不能重复建档'
const global = {
  stubs: {
    AppDialog: {
      props: ['modelValue', 'title'],
      template: '<section v-if="modelValue" :aria-label="title"><slot /><slot name="footer" /></section>',
    },
    ElDrawer: true,
  },
}

function ledgerOf(productId: number) {
  return {
    product: { productId, productCode: productId === 1 ? 'P-2612-001' : 'P-2612-002', productName: productId === 1 ? '抽屉盒' : '手提袋' },
    hasArchive: productId === 1,
    filmNo: productId === 1 ? 'FL-2612-001' : null,
    master: productId === 1 ? { masterId: 1, productId: 1, revision: 2 } : null,
    currentVersion: productId === 1 ? { versionId: 11, versionNo: 1, status: 'PUBLISHED' } : null,
    styles: [],
    summary: { styleCount: 0, availableCopyCount: 0, availablePlateCount: 0 },
  }
}

beforeEach(() => {
  resetFilmDemoData()
  api.listProductPage.mockReset().mockResolvedValue({
    data: { records: [
      { productId: 1, productCode: 'P-2612-001', productName: '抽屉盒' },
      { productId: 2, productCode: 'P-2612-002', productName: '手提袋' },
    ] },
  })
  api.archivedProductIds.mockReset().mockResolvedValue({ data: [1] })
  api.createProductArchive.mockReset().mockResolvedValue({
    data: { productId: 2, filmNo: 'FL-2612-002', versionNo: 1, status: 'PUBLISHED' },
  })
  api.inkHistory.mockReset().mockResolvedValue({ data: [] })
  api.productFilmLedger.mockReset().mockImplementation((productId: number) => Promise.resolve({ data: ledgerOf(productId) }))
})

async function openCreate(prefill?: number) {
  const wrapper = mount(Products, { global: { ...global, plugins: [createPinia()] } })
  await flushPromises()
  const state = (wrapper.vm as any).$.setupState
  await state.openCreate(prefill)
  await flushPromises()
  return { wrapper, state }
}

function fillValidDraft(state: any) {
  state.form.productCode = 'P-2612-002'
  state.onProductChange('P-2612-002')
  state.form.designImage = IMAGE
  Object.assign(state.form.rows[0], { name: '覆黑', colorNo: '9001', image: IMAGE })
}

describe('新建菲林按产品拦截已建档（dev-20261208-134）', () => {
  it('打开弹窗时已建档产品不在候选，未建档产品可选中；只发一次批量判断请求', async () => {
    const { wrapper, state } = await openCreate()

    expect(api.archivedProductIds).toHaveBeenCalledTimes(1)
    expect(state.allCandidates.map((item: any) => item.code)).toEqual(['P-2612-001', 'P-2612-002'])
    expect(state.candidates.map((item: any) => item.code)).toEqual(['P-2612-002'])

    const dialog = wrapper.find('[aria-label="新建菲林规范"]')
    expect(dialog.text()).not.toContain('P-2612-001 抽屉盒')
    expect(state.selectedArchivedProduct).toBeNull()
    wrapper.unmount()
  })

  it('强制带入已建档产品立即红字提示，录入区与提交按钮禁用且不发建档请求', async () => {
    const warning = vi.spyOn(ElMessage, 'warning').mockImplementation(() => ({} as any))
    const { wrapper, state } = await openCreate(1)

    expect(state.selectedArchivedProduct?.productId).toBe(1)
    const dialog = wrapper.find('[aria-label="新建菲林规范"]')
    expect(dialog.text()).toContain(ARCHIVED_MESSAGE)
    expect(dialog.find('.archive-alert').exists()).toBe(true)

    const submit = dialog.findAll('button').find((button) => button.text() === '建档并发布 V1')
    expect(submit?.attributes('disabled')).toBeDefined()
    const rowInputs = dialog.findAll('.create-style-table input')
    expect(rowInputs.length).toBeGreaterThan(0)
    expect(rowInputs.every((input) => input.attributes('disabled') !== undefined)).toBe(true)

    await state.submitCreate()
    expect(api.createProductArchive).not.toHaveBeenCalled()
    expect(warning).toHaveBeenCalledTimes(1)
    expect(warning).toHaveBeenCalledWith(ARCHIVED_MESSAGE)
    wrapper.unmount()
  })

  it('未建档产品可完整填写并成功建档；后端 409 兜底时只提示一条', async () => {
    const warning = vi.spyOn(ElMessage, 'warning').mockImplementation(() => ({} as any))
    const { wrapper, state } = await openCreate()
    fillValidDraft(state)

    api.createProductArchive.mockRejectedValueOnce(new Error(ARCHIVED_MESSAGE))
    await state.submitCreate()
    expect(api.createProductArchive).toHaveBeenCalledTimes(1)
    expect(warning).toHaveBeenCalledTimes(1)
    expect(warning).toHaveBeenCalledWith(ARCHIVED_MESSAGE)
    expect(state.createVisible).toBe(true)

    await state.submitCreate()
    expect(api.createProductArchive).toHaveBeenCalledTimes(2)
    expect(state.createVisible).toBe(false)
    wrapper.unmount()
  })

  it('已建档批量查询失败时回退全量候选，提交仍由后端 409 兜底', async () => {
    api.archivedProductIds.mockRejectedValueOnce(new Error('404'))
    const { wrapper, state } = await openCreate()
    expect(state.candidates.map((item: any) => item.code)).toEqual(['P-2612-001', 'P-2612-002'])
    expect(state.selectedArchivedProduct).toBeNull()
    wrapper.unmount()
  })
})
