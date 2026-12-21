import { shallowMount, flushPromises } from '@vue/test-utils'
import { afterEach, expect, it, vi } from 'vitest'
import { ElMessageBox } from 'element-plus'
import Index from '../../index.vue'
const api = vi.hoisted(() => ({
  preview: vi.fn(),
  submit: vi.fn(),
  get: vi.fn(),
  allowed: vi.fn(),
}))
vi.mock('@/utils/request', () => ({ default: { get: api.get } }))
vi.mock('@/api/product/routing', () => ({
  productRouteApi: { getPrintFreezePreview: api.preview, submitProductRoute: api.submit },
}))
vi.mock('@/directives', () => ({ hasPermi: api.allowed }))
vi.mock('vue-router', () => ({ onBeforeRouteLeave: vi.fn() }))
const wrappers: any[] = []
afterEach(() => {
  wrappers.splice(0).forEach((w) => w.unmount())
  vi.clearAllMocks()
  vi.restoreAllMocks()
})
async function setup() {
  api.get.mockResolvedValue({ data: { records: [], total: 0 } })
  api.allowed.mockReturnValue(true)
  vi.spyOn(ElMessageBox, 'confirm').mockResolvedValue('confirm')
  const w = shallowMount(Index, {
    global: {
      directives: { loading: {}, hasPermi: {} },
      stubs: {
        RouteFormDialog: { name: 'RouteFormDialog', props: ['modelValue', 'routingId', 'printIssue'], template: '<div />' },
      },
    },
  })
  wrappers.push(w)
  await flushPromises()
  const state = (w.vm as any).$.setupState
  state.versions = [{ routingId: 5 }]
  return { w, state }
}
it('提交校验失败沿用后端原因，定位到该版本的印刷编辑，不调用提交', async () => {
  const { w, state } = await setup()
  api.preview.mockRejectedValue(new Error('印刷工序【覆黑】必须选择一个菲林样式后才能提交或批准'))
  await state.handleVersionAction('submit', { id: 5, version: 'V1' })
  await flushPromises()
  expect(api.submit).not.toHaveBeenCalled()
  expect(state.formVisible).toBe(true)
  expect(state.formId).toBe(5)
  expect(state.formPrintIssue).toContain('覆黑')
  expect(w.findComponent({ name: 'RouteFormDialog' }).props('printIssue')).toContain('覆黑')
})
it('没有编辑权限时仅显示错误，不新增编辑入口；预检通过继续现有提交', async () => {
  const { state } = await setup()
  api.allowed.mockReturnValue(false)
  api.preview.mockRejectedValueOnce(new Error('色版已停用'))
  await state.handleVersionAction('submit', { id: 5, version: 'V1' })
  expect(state.formVisible).toBe(false)
  api.preview.mockResolvedValueOnce({
    data: [{ processName: '覆黑', styleNo: 'S1', versionNo: 2 }],
  })
  api.submit.mockResolvedValueOnce({ data: null })
  await state.handleVersionAction('submit', { id: 5, version: 'V1' })
  expect(api.submit).toHaveBeenCalledWith(5)
})
