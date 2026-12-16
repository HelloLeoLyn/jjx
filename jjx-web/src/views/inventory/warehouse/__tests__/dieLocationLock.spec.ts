import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import { nextTick } from 'vue'
import LocationPage from '../location.vue'

const api = vi.hoisted(() => ({
  children: vi.fn(),
  naming: vi.fn(),
  generate: vi.fn(),
  add: vi.fn(),
  update: vi.fn(),
  updateStatus: vi.fn(),
  delete: vi.fn(),
  importLocation: vi.fn(),
  getOptions: vi.fn(),
  getItems: vi.fn(),
}))
const route = vi.hoisted(() => ({ name: 'DieLocation' as string | undefined, query: {} as Record<string, string> }))

vi.mock('@/api/inventory/location', () => ({ locationApi: api }))
vi.mock('@/api/inventory/warehouse', () => ({ warehouseApi: api }))
vi.mock('@/api/system/dict', () => ({ dictApi: api }))
vi.mock('@/directives', () => ({ hasPermi: () => true }))
vi.mock('vue-router', () => ({ useRoute: () => route }))

const wrappers: VueWrapper[] = []

function render() {
  const wrapper = mount(LocationPage, {
    attachTo: document.body,
    global: { plugins: [ElementPlus], directives: { hasPermi: () => {} } },
  })
  wrappers.push(wrapper)
  return wrapper
}

async function settle() {
  await flushPromises()
  await nextTick()
  await new Promise(resolve => setTimeout(resolve, 20))
}

function formLabels(wrapper: VueWrapper) {
  const form = wrapper.element.querySelector('form')
  return Array.from(form?.querySelectorAll('.el-form-item') || []).map(item => item.textContent || '')
}

beforeEach(() => {
  vi.clearAllMocks()
  route.name = 'DieLocation'
  route.query = { warehouseId: '1' }
  api.getOptions.mockResolvedValue({
    data: [
      { warehouseId: '1', warehouseCode: 'WH-FG', warehouseName: '成品仓' },
      { warehouseId: '5', warehouseCode: 'WH-DIE', warehouseName: '刀模仓' },
      { warehouseId: '6', warehouseCode: 'WH-FLM', warehouseName: '菲林仓' },
    ],
  })
  api.getItems.mockResolvedValue({ data: [] })
  api.children.mockResolvedValue({ data: [] })
  api.naming.mockResolvedValue({ data: { warehouseId: 5, warehouseCode: 'WH-DIE', codePrefix: 'D' } })
})

afterEach(() => {
  wrappers.splice(0).forEach(wrapper => wrapper.unmount())
  document.body.innerHTML = ''
})

describe('刀模库位入口锁定刀模仓（dev-20261215-024）', () => {
  it('DieLocation 路由锁死 WH-DIE：忽略 query 仓库、隐藏仓库选择，仍按懒加载取首层', async () => {
    const wrapper = render()
    await settle()
    const vm = wrapper.vm as any

    expect(vm.isDieLocation).toBe(true)
    expect(vm.warehouseId).toBe(5)
    expect(api.children).toHaveBeenCalledWith(5)
    expect(api.naming).toHaveBeenCalledWith(5)
    expect(formLabels(wrapper).some(label => label.includes('仓库'))).toBe(false)
    expect(wrapper.find('form .el-select').exists()).toBe(false)
  })

  it('非刀模库位入口保持原行为：按 query.warehouseId 选仓并保留仓库选择', async () => {
    route.name = 'WarehouseLocation'
    route.query = { warehouseId: '1' }
    const wrapper = render()
    await settle()
    const vm = wrapper.vm as any

    expect(vm.isDieLocation).toBe(false)
    expect(vm.warehouseId).toBe(1)
    expect(api.children).toHaveBeenCalledWith(1)
    expect(formLabels(wrapper).some(label => label.includes('仓库'))).toBe(true)
    expect(wrapper.find('form .el-select').exists()).toBe(true)
  })

  it('FilmLocation 路由锁死 WH-FLM：忽略 query 仓库、隐藏仓库选择，不显示刀模仓', async () => {
    route.name = 'FilmLocation'
    route.query = { warehouseId: '1' }
    const wrapper = render()
    await settle()
    const vm = wrapper.vm as any

    expect(vm.isFilmLocation).toBe(true)
    expect(vm.isDieLocation).toBe(false)
    expect(vm.warehouseId).toBe(6)
    expect(api.children).toHaveBeenCalledWith(6)
    expect(api.naming).toHaveBeenCalledWith(6)
    expect(formLabels(wrapper).some(label => label.includes('仓库'))).toBe(false)
    expect(wrapper.find('form .el-select').exists()).toBe(false)
  })

  it('找不到 WH-FLM 时不回退到其它仓库，也不加载库位', async () => {
    route.name = 'FilmLocation'
    api.getOptions.mockResolvedValue({
      data: [{ warehouseId: '5', warehouseCode: 'WH-DIE', warehouseName: '刀模仓' }],
    })
    const wrapper = render()
    await settle()
    const vm = wrapper.vm as any

    expect(vm.warehouseId).toBeUndefined()
    expect(api.children).not.toHaveBeenCalled()
  })

  it('找不到 WH-DIE 时不回退到其它仓库，也不加载库位', async () => {
    route.name = 'DieLocation'
    api.getOptions.mockResolvedValue({
      data: [{ warehouseId: '1', warehouseCode: 'WH-FG', warehouseName: '成品仓' }],
    })
    const wrapper = render()
    await settle()
    const vm = wrapper.vm as any

    expect(vm.warehouseId).toBeUndefined()
    expect(api.children).not.toHaveBeenCalled()
  })
})
