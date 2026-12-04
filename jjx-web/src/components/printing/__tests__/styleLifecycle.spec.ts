import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount, shallowMount } from '@vue/test-utils'
import Styles from '@/views/product/film/model/styles/index.vue'
import FilmForm from '@/views/product/film/model/films/components/FilmFormDialog.vue'

const api = vi.hoisted(() => ({ styles: vi.fn(), activateStyle: vi.fn() }))
const box = vi.hoisted(() => ({ prompt: vi.fn(), confirm: vi.fn() }))
const msgs = vi.hoisted(() => ({ success: vi.fn(), warning: vi.fn(), error: vi.fn() }))
vi.mock('@/api/product/film', () => ({ filmModelApi: api }))
vi.mock('element-plus', async original => ({ ...(await original<typeof import('element-plus')>()), ElMessageBox: box, ElMessage: msgs }))
vi.mock('@/api/system/attachment', () => ({ attachmentApi: { downloadUrl: vi.fn() } }))
vi.mock('@/views/product/film/model/components/StyleFormDialog.vue', () => ({ default: { template: '<div />' } }))
vi.mock('../StyleDisableImpactDialog.vue', () => ({ default: { template: '<div />' } }))
const global = { directives: { loading: {}, hasPermi: {} } }
const styling = (styleId: number, styleNo: string, status: string, revision: number) => ({ styleId, styleNo, name: `${styleNo}名称`, status, revision })
beforeEach(() => {
  vi.clearAllMocks()
  api.styles.mockResolvedValue({ data: { records: [
    styling(1, 'ST1', 'DRAFT', 0),
    styling(2, 'ST2', 'ACTIVE', 1),
    styling(3, 'ST3', 'DISABLED', 2),
  ], total: 3 } })
  api.activateStyle.mockResolvedValue({ data: {} })
  box.confirm.mockResolvedValue('confirm')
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
  it('启用只弹确认不填原因；取消不写入', async () => {
    const wrapper = mount(Styles, { global }); await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    await state.changeStatus({ styleId: 3, styleNo: 'ST3', name: 'ST3名称', revision: 2 }, 'ACTIVE')
    expect(box.confirm).toHaveBeenCalledTimes(1)
    expect(box.prompt).not.toHaveBeenCalled()
    expect(api.activateStyle).toHaveBeenCalledWith(3, { expectedRevision: 2 })
    box.confirm.mockRejectedValueOnce('cancel')
    await state.changeStatus({ styleId: 1, styleNo: 'ST1', name: 'ST1名称', revision: 0 }, 'ACTIVE')
    expect(api.activateStyle).toHaveBeenCalledTimes(1)
    wrapper.unmount()
  })
  it('只有草稿和已停用样式允许勾选', async () => {
    const wrapper = mount(Styles, { global }); await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    expect(state.canEnable({ status: 'DRAFT' })).toBe(true)
    expect(state.canEnable({ status: 'DISABLED' })).toBe(true)
    expect(state.canEnable({ status: 'ACTIVE' })).toBe(false)
    wrapper.unmount()
  })
  it('批量启用逐条提交，失败条目单独汇总且不阻断其他行', async () => {
    const wrapper = mount(Styles, { global }); await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    api.activateStyle
      .mockResolvedValueOnce({ data: {} })
      .mockRejectedValueOnce(new Error('样式已变化，请刷新后重试'))
    state.selectedRows = [styling(1, 'ST1', 'DRAFT', 0), styling(3, 'ST3', 'DISABLED', 2)]
    await state.batchEnable()
    expect(api.activateStyle).toHaveBeenCalledTimes(2)
    expect(api.activateStyle).toHaveBeenNthCalledWith(1, 1, { expectedRevision: 0 })
    expect(api.activateStyle).toHaveBeenNthCalledWith(2, 3, { expectedRevision: 2 })
    expect(msgs.warning).toHaveBeenCalledWith(expect.stringContaining('成功 1 条，失败 1 条'))
    expect(state.selectedRows).toEqual([])
    wrapper.unmount()
  })
  it('批量启用确认被取消时不提交', async () => {
    const wrapper = mount(Styles, { global }); await flushPromises()
    const state = (wrapper.vm as any).$.setupState
    box.confirm.mockRejectedValueOnce('cancel')
    state.selectedRows = [styling(1, 'ST1', 'DRAFT', 0)]
    await state.batchEnable()
    expect(api.activateStyle).not.toHaveBeenCalled()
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
