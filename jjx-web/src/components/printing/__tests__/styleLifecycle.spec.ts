import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount, shallowMount } from '@vue/test-utils'
import Styles from '@/views/product/film/model/styles/index.vue'
import FilmForm from '@/views/product/film/model/films/components/FilmFormDialog.vue'

const api = vi.hoisted(() => ({ styles: vi.fn(), activateStyle: vi.fn() }))
const prompt = vi.hoisted(() => vi.fn())
vi.mock('@/api/product/film', () => ({ filmModelApi: api }))
vi.mock('element-plus', async original => ({ ...(await original<typeof import('element-plus')>()), ElMessageBox: { prompt }, ElMessage: { success: vi.fn(), warning: vi.fn(), error: vi.fn() } }))
vi.mock('@/api/system/attachment', () => ({ attachmentApi: { downloadUrl: vi.fn() } }))
vi.mock('@/views/product/film/model/components/StyleFormDialog.vue', () => ({ default: { template: '<div />' } }))
vi.mock('../StyleDisableImpactDialog.vue', () => ({ default: { template: '<div />' } }))
const global = { directives: { loading: {}, hasPermi: {} } }
beforeEach(() => {
  vi.clearAllMocks()
  api.styles.mockResolvedValue({ data: { records: [
    { styleId: 1, styleNo: 'ST1', status: 'DRAFT', revision: 0 },
    { styleId: 2, styleNo: 'ST2', status: 'ACTIVE', revision: 1 },
    { styleId: 3, styleNo: 'ST3', status: 'DISABLED', revision: 2 },
  ], total: 3 } })
  api.activateStyle.mockResolvedValue({ data: {} }); prompt.mockResolvedValue({ value: '恢复生产使用' })
})
describe('样式启停入口与新业务选择', () => {
  it('草稿有停用、停用样式有重新启用且不展示编辑', async () => {
    const wrapper = mount(Styles, { global }); await flushPromises()
    const rows = wrapper.findAll('.el-table__body tbody tr')
    expect(rows[0].text()).toContain('停用'); expect(rows[0].text()).toContain('启用')
    expect(rows[2].text()).toContain('重新启用'); expect(rows[2].text()).not.toContain('编辑')
    const state = (wrapper.vm as any).$.setupState
    await state.changeStatus({ styleId: 1, revision: 0 }, 'DISABLED')
    expect(state.disableDialog).toBe(true); expect(state.disableStyleId).toBe(1)
    expect(api.activateStyle).not.toHaveBeenCalled()
    wrapper.unmount()
  })
  it('重新启用提交原因与预期版本；取消不写入', async () => {
    const wrapper = mount(Styles, { global }); await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    await state.changeStatus({ styleId: 3, revision: 2 }, 'ACTIVE')
    expect(api.activateStyle).toHaveBeenCalledWith(3, { expectedRevision: 2, reason: '恢复生产使用' })
    prompt.mockRejectedValueOnce('cancel')
    await state.changeStatus({ styleId: 1, revision: 0 }, 'ACTIVE')
    expect(api.activateStyle).toHaveBeenCalledTimes(1)
    wrapper.unmount()
  })
  it('档案样式库禁选停用样式，确认也再次过滤；已有历史引用保留', async () => {
    const wrapper = shallowMount(FilmForm, { props: { modelValue: false }, global })
    const state = (wrapper.vm as any).$.setupState
    expect(state.canPickStyle({ styleId: 3, status: 'DISABLED' })).toBe(false)
    expect(state.canPickStyle({ styleId: 2, status: 'ACTIVE' })).toBe(true)
    state.rows = [{ styleId: 3, name: '历史引用' }]
    state.pickSelection = [{ styleId: 4, status: 'DISABLED' }, { styleId: 2, status: 'ACTIVE' }]
    state.confirmPick()
    expect(state.rows.map((row: any) => row.styleId)).toEqual([3, 2])
    wrapper.unmount()
  })
})
