import { describe, expect, it, vi } from 'vitest'
import { shallowMount } from '@vue/test-utils'
import ResourcePage from '../index.vue'

vi.mock('@/directives', () => ({ hasPermi: () => true, hasRole: () => true }))

const api = vi.hoisted(() => ({
  frames: vi.fn().mockResolvedValue({ data: { records: [], total: 0 } }),
  dies: vi.fn().mockResolvedValue({ data: { records: [], total: 0 } }),
}))
const route = vi.hoisted(() => ({ name: 'DieLedger' }))

vi.mock('vue-router', async (original) => ({ ...(await original<typeof import('vue-router')>()), useRoute: () => route }))
vi.mock('@/utils/format', () => ({ download: vi.fn() }))
vi.mock('@/api/engineering/resource', () => ({ engineeringResourceApi: api }))
vi.mock('@/api/product', () => ({ searchProduct: vi.fn() }))

function render(name: string) {
  route.name = name
  return shallowMount(ResourcePage, {
    global: {
      renderStubDefaultSlot: true,
      directives: { hasPermi: () => {}, loading: () => {} },
      stubs: {
        ElCard: { template: '<section><slot name="header"/><slot/></section>' },
        ElTable: { template: '<table/> ' },
        ElDialog: { template: '<aside/>' },
        Pagination: true,
        TableActionColumn: true,
      },
    },
  })
}

describe('刀模台账路由名切换（dev-20261215-024）', () => {
  it('菜单 375 route_name=DieLedger 时进入刀模台账，不落到网版台账', () => {
    const wrapper = render('DieLedger')
    expect(api.dies).toHaveBeenCalled()
    expect(wrapper.text()).toContain('新增刀模')
    expect(wrapper.text()).toContain('导入刀模')
    expect(wrapper.text()).not.toContain('历史网版台账')
    wrapper.unmount()
  })

  it('兼容旧路由名 EngineeringDieResource（回归）', () => {
    const wrapper = render('EngineeringDieResource')
    expect(api.dies).toHaveBeenCalled()
    expect(wrapper.text()).toContain('新增刀模')
    expect(wrapper.text()).not.toContain('历史网版台账')
    wrapper.unmount()
  })
})
