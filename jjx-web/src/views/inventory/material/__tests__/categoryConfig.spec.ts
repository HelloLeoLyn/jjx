import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import CategoryConfig from '../category-config.vue'

vi.mock('../category.vue', async () => {
  const { defineComponent } = await import('vue')
  return {
    default: defineComponent({
      name: 'CategoryPage',
      emits: ['attribute-config'],
      template: '<div data-test="category-page" />',
    }),
  }
})
vi.mock('../attribute-config.vue', async () => {
  const { defineComponent } = await import('vue')
  return {
    default: defineComponent({
      name: 'AttributeConfigPage',
      props: ['categoryId'],
      emits: ['back'],
      template: '<div data-test="attribute-config" :data-category-id="categoryId" />',
    }),
  }
})

const routePath = '/inventory/material-admin/category-config'

async function create(query: Record<string, string> = {}) {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [{ path: routePath, component: { template: '<div />' } }],
  })
  await router.push({ path: routePath, query })
  await router.isReady()
  const wrapper = mount(CategoryConfig, { global: { plugins: [router] } })
  await flushPromises()
  return { wrapper, router }
}
const stateOf = (wrapper: Awaited<ReturnType<typeof create>>['wrapper']) =>
  (wrapper.vm as any).$.setupState

beforeEach(() => {
  vi.clearAllMocks()
})

describe('物料品类配置路由页', () => {
  it('默认显示分类列表，不再保留属性模板/命名与规格旧页签', async () => {
    const { wrapper, router } = await create()
    expect(wrapper.find('[data-test="category-page"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="attribute-config"]').exists()).toBe(false)
    expect(wrapper.find('.category-config-tabs').exists()).toBe(false)
    expect(router.currentRoute.value.query.categoryId).toBeUndefined()
    wrapper.unmount()
  })

  it('分类页抛出属性配置事件后带 categoryId 进入子页，分类列表实例保留', async () => {
    const { wrapper, router } = await create()
    const categoryPage = wrapper.findComponent({ name: 'CategoryPage' })
    categoryPage.vm.$emit('attribute-config', 23)
    await flushPromises()
    expect(router.currentRoute.value.query.categoryId).toBe('23')
    expect(wrapper.find('[data-test="category-page"]').exists()).toBe(true)
    expect(wrapper.get('[data-test="category-page"]').attributes('style')).toContain('display: none')
    expect(wrapper.get('[data-test="attribute-config"]').attributes('data-category-id')).toBe('23')
    wrapper.unmount()
  })

  it('直接以 categoryId 打开时只显示属性配置子页，返回后加载分类列表', async () => {
    const { wrapper, router } = await create({ categoryId: '23' })
    expect(wrapper.find('[data-test="category-page"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="attribute-config"]').attributes('data-category-id')).toBe('23')

    wrapper.findComponent({ name: 'AttributeConfigPage' }).vm.$emit('back')
    await flushPromises()
    expect(router.currentRoute.value.query.categoryId).toBeUndefined()
    expect(wrapper.find('[data-test="attribute-config"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="category-page"]').exists()).toBe(true)
    wrapper.unmount()
  })

  it('浏览器路由变化同步切换列表与子页', async () => {
    const { wrapper, router } = await create()
    await router.push({ path: routePath, query: { categoryId: '17' } })
    await flushPromises()
    expect(wrapper.get('[data-test="attribute-config"]').attributes('data-category-id')).toBe('17')
    await router.push({ path: routePath })
    await flushPromises()
    expect(wrapper.find('[data-test="attribute-config"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="category-page"]').attributes('style') || '').toBe('')
    wrapper.unmount()
  })
})
