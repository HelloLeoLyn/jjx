import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import Panel from '../ProductInkBatchPanel.vue'
import { inkBatchApi } from '@/api/engineering/inkBatch'

const auth = vi.hoisted(() => ({ view: true, edit: true }))
const { push } = vi.hoisted(() => ({ push: vi.fn() }))
vi.mock('@/store/modules/user', () => ({
  useUserStore: () => ({
    hasPermission: (permission: string) =>
      permission === 'engineering:film:view' ? auth.view : auth.edit,
  }),
}))
vi.mock('vue-router', () => ({ useRouter: () => ({ push }) }))
vi.mock('@/api/engineering/inkBatch', () => ({
  inkBatchApi: { list: vi.fn(), detail: vi.fn() },
}))

const record = {
  batchId: 1,
  revision: 1,
  tankNo: '红罐A',
  colorNo: 'RED',
  colorSample: '#ff0000',
  machineType: '产品7',
  worker: '李调墨',
  mixedDate: '2026-12-05',
  solvent: '慢干水',
  remainingGrams: 12.5,
  status: 'AVAILABLE',
  sourceType: 'WORK_SPEC',
  sourceNo: 'V1.0',
  materials: [{ name: '红墨', weight: 10, percentage: 100 }],
}
const wrappers: ReturnType<typeof mount>[] = []
function render() {
  const wrapper = mount(Panel, {
    props: { productId: 7, productCode: 'P7', productName: '产品7' },
  })
  wrappers.push(wrapper)
  return wrapper
}
beforeEach(() => {
  vi.clearAllMocks()
  auth.view = true
  auth.edit = true
  vi.mocked(inkBatchApi.list).mockResolvedValue({
    data: { records: [record], total: 1 },
  } as any)
  vi.mocked(inkBatchApi.detail).mockResolvedValue({ data: record } as any)
})
afterEach(() => wrappers.splice(0).forEach((wrapper) => wrapper.unmount()))

describe('产品作业规范油墨调配记录只读展示', () => {
  it('按产品读取工程管理/油墨调配记录并展示', async () => {
    const wrapper = render()
    await flushPromises()
    expect(inkBatchApi.list).toHaveBeenCalledWith({
      productId: 7,
      pageNum: 1,
      pageSize: 20,
    })
    expect(wrapper.text()).toContain('红罐A')
    expect(wrapper.text()).toContain('李调墨')
    expect(wrapper.text()).toContain('共 1 条记录')
  })

  it('无记录时给出空态', async () => {
    vi.mocked(inkBatchApi.list).mockResolvedValue({
      data: { records: [], total: 0 },
    } as any)
    const wrapper = render()
    await flushPromises()
    expect(wrapper.text()).toContain('该产品暂无油墨调配记录')
  })

  it('无查看权限时不请求并提示', async () => {
    auth.view = false
    const wrapper = render()
    await flushPromises()
    expect(inkBatchApi.list).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('无油墨调配查看权限')
  })

  it('工具栏不再渲染「发起调配」', async () => {
    const wrapper = render()
    await flushPromises()
    expect(wrapper.findAll('button').some((button) => button.text() === '发起调配')).toBe(false)
  })

  it('去油墨调配维护带产品参数跳转（无监听者时回落到路由）', async () => {
    const wrapper = render()
    await flushPromises()
    const button = wrapper.findAll('button').find((item) => item.text() === '去油墨调配维护')
    expect(button).toBeTruthy()
    await button!.trigger('click')
    expect(push).toHaveBeenCalledWith({
      path: '/engineering/ink-batch',
      query: { productId: 7, productName: '产品7' },
    })
  })

  it('宿主持有 navigate 监听时交给宿主跳转，不再自行路由', async () => {
    const onNavigate = vi.fn()
    const wrapper = mount(Panel, {
      props: { productId: 7, productCode: 'P7', productName: '产品7' },
      attrs: { onNavigate },
    })
    wrappers.push(wrapper)
    await flushPromises()
    const button = wrapper.findAll('button').find((item) => item.text() === '去油墨调配维护')
    await button!.trigger('click')
    expect(onNavigate).toHaveBeenCalledWith('/engineering/ink-batch', {
      productId: 7,
      productName: '产品7',
    })
    expect(wrapper.emitted('navigate')?.[0]).toEqual([
      '/engineering/ink-batch',
      { productId: 7, productName: '产品7' },
    ])
    expect(push).not.toHaveBeenCalled()
  })

  it('点详情读取配方明细', async () => {
    const wrapper = render()
    await flushPromises()
    const detailButton = wrapper.findAll('button').find((button) => button.text() === '详情')
    expect(detailButton).toBeTruthy()
    await detailButton!.trigger('click')
    await flushPromises()
    expect(inkBatchApi.detail).toHaveBeenCalledWith(1)
  })
})
