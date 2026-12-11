import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, shallowMount } from '@vue/test-utils'
import ResourcePage from '../index.vue'
vi.mock('@/directives', () => ({ hasPermi: () => true, hasRole: () => true }))
import { DieStatusEnum } from '@/enums/engineering/resource'

const mocks = vi.hoisted(() => ({
  api: {
    dies: vi.fn(),
    frames: vi.fn(),
    products: vi.fn(),
    saveDie: vi.fn(),
    associateDieProducts: vi.fn(),
    unlinkDieProduct: vi.fn(),
    maintenance: vi.fn(),
    dieUsages: vi.fn(),
  },
  message: { warning: vi.fn(), success: vi.fn(), error: vi.fn() },
}))
vi.mock('vue-router', async original => ({
  ...(await original<typeof import('vue-router')>()),
  useRoute: () => ({ name: 'EngineeringDieResource' }),
}))
vi.mock('@/utils/request', () => ({ default: {} }))
vi.mock('@/api/engineering/resource', () => ({ engineeringResourceApi: mocks.api }))
vi.mock('@/api/system/attachment', () => ({ attachmentApi: { list: vi.fn(), upload: vi.fn() } }))
vi.mock('@/api/product', () => ({ searchProduct: vi.fn() }))
vi.mock('@/utils/format', () => ({ download: vi.fn() }))
vi.mock('element-plus', async original => ({
  ...(await original<typeof import('element-plus')>()),
  ElMessage: mocks.message,
}))

const wrappers: ReturnType<typeof shallowMount>[] = []
const linkedDie = { die_id: 1, die_no: 'DM-000001', status: DieStatusEnum.AVAILABLE.value, is_effective: true }
const pendingDie = { die_id: 2, die_no: 'DM-000002', status: DieStatusEnum.AVAILABLE.value, is_effective: false }

function render() {
  const w = shallowMount(ResourcePage, {
    global: {
      renderStubDefaultSlot: true,
      directives: { hasPermi: () => {}, loading: () => {} },
      stubs: {
        ElAlert: { props: ['title'], template: '<p role="alert">{{ title }}</p>' },
        ElCard: { template: '<section><slot name="header"/><slot/></section>' },
        ElTable: { props: ['data'], template: '<div><slot/></div>' },
        ElTableColumn: { template: '<span />' },
        ElDialog: {
          props: ['modelValue'],
          template: '<aside v-if="modelValue"><slot/><slot name="footer"/></aside>',
        },
        ElDrawer: { props: ['modelValue'], template: '<aside v-if="modelValue"><slot/></aside>' },
        Pagination: true,
        TableActionColumn: true,
      },
    },
  })
  wrappers.push(w)
  return w
}
const state = (w: ReturnType<typeof shallowMount>) => (w.vm as any).$.setupState

beforeEach(() => {
  vi.clearAllMocks()
  mocks.api.dies.mockResolvedValue({ data: { records: [linkedDie, pendingDie], total: 2 } })
  mocks.api.products.mockResolvedValue({ data: [] })
  mocks.api.saveDie.mockResolvedValue({ data: 1 })
  mocks.api.associateDieProducts.mockResolvedValue({ data: null })
  mocks.api.unlinkDieProduct.mockResolvedValue({ data: null })
  mocks.api.dieUsages.mockResolvedValue({ data: [] })
  mocks.api.maintenance.mockResolvedValue({ data: [] })
})
afterEach(() => {
  wrappers.splice(0).forEach(w => w.unmount())
})

describe('刀模关联产品（dev-20261205-022）', () => {
  it('新建刀模未选已建档产品时不提交，并提示先建产品', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    s.dieForm.machineModels = []
    await s.saveDie()
    expect(mocks.message.warning).toHaveBeenCalledWith(expect.stringContaining('已建档产品'))
    expect(mocks.api.saveDie).not.toHaveBeenCalled()
  })

  it('待关联刀模不显示领用入口，有效刀模才显示', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    const borrow = s.dieActions.find((a: any) => a.key === 'borrow')
    expect(borrow.visible({ row: pendingDie })).toBe(false)
    expect(borrow.visible({ row: linkedDie })).toBe(true)
  })

  it('有效筛选把 effective 传给列表与导出参数', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    s.dieEffective = '1'
    await s.load()
    expect(mocks.api.dies).toHaveBeenLastCalledWith(expect.objectContaining({ effective: true }))
    s.dieEffective = '0'
    await s.load()
    expect(mocks.api.dies).toHaveBeenLastCalledWith(expect.objectContaining({ effective: false }))
  })

  it('关联产品调用后端并刷新弹窗与列表', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    mocks.api.products.mockResolvedValueOnce({ data: [{ machine_model: 'AD-001', product_id: null }] })
    await s.openLink(pendingDie)
    expect(s.linkVisible).toBe(true)
    expect(s.linkRows[0].machine_model).toBe('AD-001')
    s.linkSelected = [11]
    await s.saveLink()
    expect(mocks.api.associateDieProducts).toHaveBeenCalledWith(2, [11])
    expect(mocks.message.success).toHaveBeenCalledWith('已关联')
    expect(mocks.api.products).toHaveBeenCalledTimes(2)
  })

  it('解除关联调用后端并提示机种号保留为待关联', async () => {
    const w = render()
    await flushPromises()
    const s = state(w)
    await s.openLink(pendingDie)
    await s.unlinkProduct({ product_id: 11, machine_model: 'AD-001' })
    expect(mocks.api.unlinkDieProduct).toHaveBeenCalledWith(2, 11)
    expect(mocks.message.success).toHaveBeenCalledWith(expect.stringContaining('机种号保留'))
  })
})
