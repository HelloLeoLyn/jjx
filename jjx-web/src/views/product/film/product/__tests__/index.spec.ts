import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import { ElTooltip } from 'element-plus'
import FilmProduct from '../index.vue'

const api = vi.hoisted(() => ({
  searchProduct: vi.fn(),
  styleChains: vi.fn(),
  styleDetail: vi.fn(),
  versions: vi.fn(),
  detail: vi.fn(),
  createMaster: vi.fn(),
}))
const messages = vi.hoisted(() => ({ success: vi.fn(), error: vi.fn(), warning: vi.fn() }))
const navigation = vi.hoisted(() => ({ push: vi.fn() }))

vi.mock('@/api/product', () => ({ searchProduct: api.searchProduct }))
vi.mock('@/api/product/film', () => ({
  filmModelApi: {
    styleChains: api.styleChains,
    styleDetail: api.styleDetail,
  },
  filmVersionApi: {
    versions: api.versions,
    detail: api.detail,
    createMaster: api.createMaster,
  },
}))
vi.mock('@/api/system/attachment', () => ({
  attachmentApi: { downloadUrl: (id: number) => `/api/system/attachment/download/${id}` },
}))
vi.mock('vue-router', () => ({ useRouter: () => navigation }))
vi.mock('element-plus', async (original) => ({
  ...(await original<typeof import('element-plus')>()),
  ElMessage: messages,
}))

const global = {
  directives: { loading: {}, hasPermi: {} },
  stubs: {
    ElDrawer: { props: ['modelValue'], template: '<div v-if="modelValue"><slot /></div>' },
  },
}

const product = { productId: 9, productCode: 'P009', productName: '面板产品', machineModel: 'M-009' }
const master = { masterId: 3, productId: 9, revision: 1 }
const styleRows = [
  {
    styleId: 1,
    styleNo: 'ST-001',
    name: '反印黑色',
    colorNo: 'BLK',
    printSide: '正面',
    finish: '哑光',
    mesh: 300,
    status: 'ACTIVE',
  },
  {
    styleId: 2,
    styleNo: 'ST-002',
    name: '反印红色',
    colorNo: 'RED',
    printSide: '反面',
    finish: '亮光',
    mesh: 350,
    status: 'DRAFT',
  },
]
const publishedVersion = {
  versionId: 12,
  versionNo: 3,
  status: 'PUBLISHED',
  revision: 2,
  publishedBy: '张三',
  publishedTime: '2026-12-01 10:00:00',
}

function businessError(message: string, code: number) {
  return Object.assign(new Error(message), { bizCode: code })
}

function mountPage() {
  return mount(FilmProduct, { global })
}

async function selectProduct(wrapper: ReturnType<typeof mountPage>) {
  const state = (wrapper.vm as any).$.setupState
  await state.searchProducts('P009')
  await flushPromises()
  await state.onProductChange(9)
  await flushPromises()
  return state
}

beforeEach(() => {
  vi.clearAllMocks()
  api.searchProduct.mockResolvedValue({ data: [product] })
  api.styleChains.mockResolvedValue({ data: { records: styleRows.map((row) => ({ ...row })), total: styleRows.length } })
  api.styleDetail.mockResolvedValue({ data: { imageFileId: 77 } })
  api.versions.mockResolvedValue({ data: { master, records: [publishedVersion], total: 1 } })
  api.detail.mockResolvedValue({ data: { content: { styles: [{ styleId: 1 }, { styleId: 2 }] } } })
  api.createMaster.mockResolvedValue({ data: master })
})

describe('产品菲林原型页', () => {
  it('选择产品后按产品加载样式与版本，渲染一行一个样式和当前生效版本', async () => {
    const wrapper = mountPage()
    const state = await selectProduct(wrapper)

    expect(api.searchProduct).toHaveBeenCalledWith('P009', undefined, 'active')
    expect(api.styleChains).toHaveBeenCalledWith({ productId: 9, pageNum: 1, pageSize: 200 })
    expect(api.versions).toHaveBeenCalledWith(9, { pageNum: 1, pageSize: 50 })
    expect(state.styles).toHaveLength(2)
    expect(state.hasMaster).toBe(true)
    expect(state.publishedStyleCount).toBe(2)

    const text = wrapper.text()
    expect(text).toContain('ST-001')
    expect(text).toContain('反印黑色')
    expect(text).toContain('V3 · 已发布')
    expect(text).toContain('张三')
    expect(text).toContain('原型 · 演示数据')
    expect(text).not.toContain('该产品还没有菲林样式，先去建立样式')
    wrapper.unmount()
  })

  it('空产品同时显示「建立菲林」和「先去建立样式」空态，并可跳转样式页', async () => {
    api.versions.mockRejectedValue(businessError('产品尚未建立菲林主档', 404))
    api.styleChains.mockResolvedValue({ data: { records: [], total: 0 } })

    const wrapper = mountPage()
    const state = await selectProduct(wrapper)

    expect(state.hasMaster).toBe(false)
    expect(state.styles).toHaveLength(0)
    const text = wrapper.text()
    expect(text).toContain('建立菲林')
    expect(text).toContain('未建立')
    expect(text).toContain('该产品还没有菲林样式，先去建立样式')

    const createStyleButton = wrapper.findAll('button').find((button) => button.text() === '去建立样式')
    expect(createStyleButton).toBeTruthy()
    await createStyleButton!.trigger('click')
    expect(navigation.push).toHaveBeenCalledWith('/engineering/film-model-styles')
    wrapper.unmount()
  })

  it('改色按钮置灰且带「随后端一起接」提示，不发起写请求', async () => {
    const wrapper = mountPage()
    await selectProduct(wrapper)

    const colorButton = wrapper.findAll('button').find((button) => button.text() === '改色')
    expect(colorButton).toBeTruthy()
    expect(colorButton!.attributes('disabled')).toBeDefined()

    const tooltip = wrapper
      .findAllComponents(ElTooltip)
      .find((item) => item.props('content') === '改色向导随后端一起接')
    expect(tooltip).toBeTruthy()

    await colorButton!.trigger('click')
    await flushPromises()
    expect(api.createMaster).not.toHaveBeenCalled()
    expect(api.styleChains).toHaveBeenCalledTimes(1)
    wrapper.unmount()
  })

  it('打开样式抽屉展示版本时间线与实体片/网版占位，并注明未接按样式生效', async () => {
    const wrapper = mountPage()
    const state = await selectProduct(wrapper)

    state.openStyleDrawer(state.styles[0])
    await nextTick()

    const text = wrapper.text()
    expect(text).toContain('原型数据，未接按样式生效')
    expect(text).toContain('V3')
    expect(text).toContain('实体片列表')
    expect(text).toContain('网版列表')
    expect(text).toContain('原型：按样式的实体片列表待后端')
    expect(text).toContain('原型：按样式的网版列表待后端')
    wrapper.unmount()
  })
})
