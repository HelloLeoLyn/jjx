import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import Dialog from '../StyleDisableImpactDialog.vue'

const api = vi.hoisted(() => ({ disableImpact: vi.fn(), applyDisableImpact: vi.fn(), styles: vi.fn() }))
const messages = vi.hoisted(() => ({ warning: vi.fn(), success: vi.fn(), error: vi.fn() }))
vi.mock('@/api/product/film', () => ({ filmModelApi: api }))
vi.mock('element-plus', async (original) => ({ ...(await original<typeof import('element-plus')>()), ElMessage: messages }))

const preview = {
  style: { styleId: 5, styleNo: 'ST5', name: '正面', status: 'ACTIVE', revision: 2 },
  productId: 1,
  groups: [
    { type: 'FILM', label: '档案', writable: true, items: [{ filmId: 1, filmNo: 'PF-1', name: '面板', styleCount: 1, onlyThisStyle: true, allowedActions: ['REBIND'], recommended: 'REBIND' }] },
    { type: 'FILM_COPY', label: '实体片', writable: false, items: [] },
    { type: 'SCREEN_PLATE', label: '网版', writable: false, items: [] },
    { type: 'SPEC_VERSION', label: '规范版本', writable: false, items: [] },
    { type: 'ROUTING_ITEM', label: '工艺路线', writable: false, items: [] },
  ],
  summary: { FILM: 1, FILM_COPY: 0, SCREEN_PLATE: 0, SPEC_VERSION: 0, ROUTING_ITEM: 0 },
}

const globalConfig = {
  directives: { loading: {} },
  stubs: {
    ElDialog: { props: ['modelValue'], emits: ['open'], template: '<aside v-if="modelValue"><slot/><slot name="footer"/></aside>', mounted() { this.$emit('open') } },
  },
}

function mountDialog() {
  return mount(Dialog, { props: { modelValue: true, styleId: 5 }, global: globalConfig })
}

beforeEach(() => {
  vi.clearAllMocks()
  api.disableImpact.mockResolvedValue({ data: preview })
  api.styles.mockResolvedValue({ data: { records: [{ styleId: 9, styleNo: 'ST9', name: '目标', status: 'ACTIVE', productId: 1 }] } })
  api.applyDisableImpact.mockResolvedValue({ data: {} })
})

describe('样式停用影响确认', () => {
  it('打开即拉预览并按五组渲染', async () => {
    const wrapper = mountDialog()
    await flushPromises()
    expect(api.disableImpact).toHaveBeenCalledWith(5)
    expect(wrapper.text()).toContain('ST5')
    expect(wrapper.text()).toContain('档案（1）')
    expect(wrapper.text()).toContain('实体片（0）')
    wrapper.unmount()
  })

  it('只剩该样式的档案未选换绑目标时拦截提交', async () => {
    const wrapper = mountDialog()
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    state.reason = '色号录错'
    await state.submit()
    expect(messages.warning).toHaveBeenCalled()
    expect(api.applyDisableImpact).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('草稿路线行可换绑并按 ROUTING_ITEM 提交', async () => {
    api.disableImpact.mockResolvedValue({
      data: {
        style: { styleId: 5, styleNo: 'ST5', name: '正面', status: 'ACTIVE', revision: 2 },
        productId: 1,
        groups: [
          { type: 'ROUTING_ITEM', label: '工艺路线', writable: true, items: [{ itemId: 27, filmId: 1, processName: '反印小保护膜', routeCode: 'R-1', routeVersion: 'V1.0', approveStatus: 1, isCurrent: 0, editable: true, allowedActions: ['KEEP', 'REBIND'], recommended: 'KEEP' }] },
        ],
        summary: { FILM: 0, FILM_COPY: 0, SCREEN_PLATE: 0, SPEC_VERSION: 0, ROUTING_ITEM: 1 },
      },
    })
    const wrapper = mountDialog()
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    state.reason = '换绑测试'
    state.setAction(state.data.groups[0].items[0], 'ROUTING_ITEM', 'REBIND')
    state.setRebind(state.data.groups[0].items[0], 'ROUTING_ITEM', 9)
    await state.submit()
    expect(api.applyDisableImpact).toHaveBeenCalledWith(
      5,
      expect.objectContaining({ items: [{ type: 'ROUTING_ITEM', id: 27, action: 'REBIND', rebindStyleId: 9 }] }),
    )
    wrapper.unmount()
  })

  it('选择换绑后按 requestId 提交并带原因', async () => {
    const wrapper = mountDialog()
    await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    state.reason = '色号录错'
    state.setRebind(state.data.groups[0].items[0], 'FILM', 9)
    await state.submit()
    expect(api.applyDisableImpact).toHaveBeenCalledWith(
      5,
      expect.objectContaining({
        expectedRevision: 2,
        reason: '色号录错',
        items: [{ type: 'FILM', id: 1, action: 'REBIND', rebindStyleId: 9 }],
      }),
    )
    expect(messages.success).toHaveBeenCalled()
    wrapper.unmount()
  })
})
