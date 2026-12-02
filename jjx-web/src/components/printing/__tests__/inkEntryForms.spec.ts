import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import Styles from '@/views/product/film/model/styles/index.vue'
import FilmFormDialog from '@/views/product/film/model/films/components/FilmFormDialog.vue'
import AppDialog from '@/components/common-ui/AppDialog.vue'
import InkInput from '../InkInput.vue'
import { StyleStatusEnum } from '@/enums/product/film'
const api = vi.hoisted(() => ({ styles: vi.fn(), films: vi.fn(), createStyle: vi.fn(), updateStyle: vi.fn(),
  styleEditable: vi.fn(), deleteStyle: vi.fn(), filmDetail: vi.fn(), createFilm: vi.fn(), updateFilm: vi.fn() }))
const messages = vi.hoisted(() => ({ confirm: vi.fn(), success: vi.fn(), error: vi.fn() }))
vi.mock('element-plus', async original => ({ ...await original<typeof import('element-plus')>(),
  ElMessageBox: { confirm: messages.confirm }, ElMessage: { success: messages.success, error: messages.error, warning: vi.fn() } }))
const attachment = vi.hoisted(() => ({ upload: vi.fn(), downloadUrl: vi.fn(() => '/image') }))
vi.mock('@/api/product/film', () => ({ filmModelApi: api }))
vi.mock('@/api/system/attachment', () => ({ attachmentApi: attachment }))
vi.mock('@/api/product', () => ({ listProductPage: vi.fn(async () => ({ data: { records: [] } })), searchProduct: vi.fn() }))
vi.mock('@/components/print/PrintFieldAutocomplete.vue', () => ({ default: { props: ['modelValue', 'field'], template: '<input :data-field="field" :value="modelValue" @input="$emit(\'update:modelValue\', $event.target.value)" />' } }))
const wrappers: ReturnType<typeof mount>[] = []
const global = { directives: { loading: {}, hasPermi: {} }, stubs: { ElDialog: { props: ['modelValue', 'width'], template: '<aside v-if="modelValue"><slot name="header"/><slot/><slot name="footer"/></aside>' } } }
const state = (w: ReturnType<typeof mount>) => (w.vm as any).$.setupState
const oldStyle = () => ({ styleId: 5, styleNo: 'ST5', name: '正面', colorNo: 'RED', inkNo: ' 历史墨 ', inkMaterialId: 99, revision: 2, status: StyleStatusEnum.DRAFT.value })
beforeEach(() => {
  vi.clearAllMocks()
  messages.confirm.mockResolvedValue('confirm')
  api.deleteStyle.mockResolvedValue({ data: null })
  api.styles.mockResolvedValue({ data: { records: [oldStyle()], total: 1 } })
  api.films.mockResolvedValue({ data: { records: [] } })
  api.styleEditable.mockResolvedValue({ data: { editable: true } })
  api.createStyle.mockResolvedValue({ data: { styleId: 6 } })
  api.updateStyle.mockResolvedValue({ data: {} })
  api.filmDetail.mockResolvedValue({ data: { filmId: 1, revision: 0, name: '档案', styles: [oldStyle()] } })
  api.createFilm.mockResolvedValue({ data: { filmId: 2, styleIds: [6] } })
  api.updateFilm.mockResolvedValue({ data: { styleIds: [] } })
  attachment.upload.mockResolvedValue({ data: 70 })
})
afterEach(() => wrappers.splice(0).forEach(w => w.unmount()))
async function styles() { const w = mount(Styles, { global }); wrappers.push(w); await flushPromises(); return w }
async function film(mode: 'create' | 'edit' = 'create') {
  const w = mount(FilmFormDialog, { props: { modelValue: false, mode, film: { filmId: 1 } }, global })
  wrappers.push(w); await w.setProps({ modelValue: true }); await flushPromises(); return w
}
describe('样式删除与色号录入，菲林档案历史油墨只读', () => {
  for (const mode of ['create', 'edit'] as const) {
    it(`${mode}档案恢复最大化，切换及Esc还原不丢草稿`, async () => {
      const w = await film(mode), s = state(w)
      s.form.name = '未保存档案'
      const dialog = w.findComponent(AppDialog)
      expect(dialog.find('button[aria-label="最大化"]').exists()).toBe(true)
      await dialog.find('button[aria-label="最大化"]').trigger('click')
      expect(dialog.findComponent(global.stubs.ElDialog).props('width')).toBe('96vw')
      expect(s.form.name).toBe('未保存档案')
      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }))
      await flushPromises()
      expect(dialog.findComponent(global.stubs.ElDialog).props('width')).toBe('min(920px, 92vw)')
      expect(dialog.find('button[aria-label="最大化"]').exists()).toBe(true)
      expect(s.form.name).toBe('未保存档案')
    })
    it(`${mode}档案可以挑选任意状态样式，防重并提交样式ID`, async () => {
      const w = await film(mode), s = state(w)
      const options = [StyleStatusEnum.DRAFT.value, StyleStatusEnum.ACTIVE.value, StyleStatusEnum.DISABLED.value]
        .map((status, index) => ({ ...oldStyle(), styleId: 20 + index, status }))
      api.styles.mockResolvedValueOnce({ data: { records: options, total: 3 } })
      s.openStylePicker(); await flushPromises()
      for (const row of s.pickRows) expect(s.canPickStyle(row)).toBe(true)
      s.onPickSelection(s.pickRows); s.confirmPick(); await flushPromises()
      for (const row of options) expect(s.canPickStyle(row)).toBe(false)
      s.onPickSelection(options); s.confirmPick(); await flushPromises()
      expect(s.rows.filter((row: any) => row.styleId >= 20)).toHaveLength(3)
      if (mode === 'create') {
        s.rows.splice(0, 1)
        s.form.designFile = new File(['design'], 'design.png', { type: 'image/png' })
      }
      await s.save()
      const payload = mode === 'create' ? api.createFilm.mock.calls[0][0] : api.updateFilm.mock.calls[0][1]
      expect(payload.styles.filter((row: any) => row.styleId >= 20)).toEqual([{ styleId: 20 }, { styleId: 21 }, { styleId: 22 }])
    })
  }
  it('样式新增与复制保留色号，新建请求不带旧油墨字段', async () => {
    const w = await styles(), s = state(w)
    s.openCreate(); await flushPromises(); s.form.name = '新样式'; s.form.colorNo = 'BLUE'
    expect(w.findComponent(InkInput).exists()).toBe(false)
    await s.save(); expect(api.createStyle).toHaveBeenLastCalledWith(expect.objectContaining({ name: '新样式', colorNo: 'BLUE' }))
    expect(api.createStyle.mock.calls.at(-1)![0]).not.toHaveProperty('inkMaterialId')
    s.copyAsNew(oldStyle()); await flushPromises()
    expect(s.form.colorNo).toBe('RED'); expect(s.form.inkNo).toBe('')
    await s.save(); expect(api.createStyle.mock.calls.at(-1)![0]).not.toHaveProperty('inkNo')
  })
  it('样式列表和编辑不展示历史油墨，修改其他字段不清理数据库历史', async () => {
    const w = await styles(), s = state(w)
    await s.openEdit(oldStyle()); await flushPromises()
    expect(w.findComponent(InkInput).exists()).toBe(false)
    expect(w.text()).not.toContain('历史墨'); expect(w.text()).not.toContain('历史油墨记录')
    s.form.name = '改名'; await s.save()
    expect(api.updateStyle).toHaveBeenCalledWith(5, expect.objectContaining({ name: '改名', inkNo: ' 历史墨 ', inkMaterialId: 99, expectedRevision: 2 }))
  })
  it('删除携带列表版本，末页仅一条时返回上一页并刷新', async () => {
    const w = await styles(), s = state(w)
    s.pageNum = 2
    const button = w.findAll('button').find(button => button.text() === '删除')
    expect(button).toBeDefined()
    await button!.trigger('click'); await flushPromises()
    expect(messages.confirm).toHaveBeenCalledWith(expect.stringContaining('ST5'), '删除样式', { type: 'warning' })
    expect(api.deleteStyle).toHaveBeenCalledWith(5, 2)
    expect(api.styles).toHaveBeenLastCalledWith(expect.objectContaining({ pageNum: 1 }))
    expect(messages.success).toHaveBeenCalledWith('样式已删除'); expect(s.removingId).toBeNull()
  })
  it('取消或后端拒绝不移除列表行、不翻页，并展示失败原因', async () => {
    const w = await styles(), s = state(w)
    s.pageNum = 2
    messages.confirm.mockRejectedValueOnce('cancel')
    await s.removeStyle(oldStyle())
    expect(api.deleteStyle).not.toHaveBeenCalled(); expect(s.rows).toHaveLength(1)
    api.deleteStyle.mockRejectedValueOnce(new Error('样式已被引用'))
    await s.removeStyle(oldStyle())
    expect(messages.error).toHaveBeenCalledWith('样式已被引用')
    expect(s.pageNum).toBe(2); expect(s.rows).toHaveLength(1); expect(s.removingId).toBeNull()
    expect(api.styles).toHaveBeenCalledTimes(1)
  })
  it('非草稿及任一引用不提供删除，重复点击只发起一次请求', async () => {
    const w = await styles(), s = state(w)
    for (const row of [
      { ...oldStyle(), status: StyleStatusEnum.ACTIVE.value },
      { ...oldStyle(), status: StyleStatusEnum.DISABLED.value },
      { ...oldStyle(), filmRefCount: 1 }, { ...oldStyle(), copyRefCount: 1 }, { ...oldStyle(), plateRefCount: 1 },
    ]) {
      expect(s.canDelete(row)).toBe(false); await s.removeStyle(row)
    }
    expect(api.deleteStyle).not.toHaveBeenCalled(); expect(messages.confirm).not.toHaveBeenCalled()
    let finish!: (value: any) => void
    api.deleteStyle.mockReturnValueOnce(new Promise(resolve => { finish = resolve }))
    const first = s.removeStyle(oldStyle()); await flushPromises()
    await s.removeStyle(oldStyle())
    expect(api.deleteStyle).toHaveBeenCalledTimes(1)
    finish({ data: null }); await first
  })
  it('菲林新建复制样式及上传图片的后续保存都不继承旧油墨', async () => {
    const w = await film(), s = state(w)
    s.copyStyleRow(oldStyle()); s.rows.splice(0, 1)
    s.form.designFile = new File(['design'], 'design.png', { type: 'image/png' })
    s.rows[0].image = { file: new File(['style'], 'style.png', { type: 'image/png' }) }
    await flushPromises(); expect(w.findComponent(InkInput).exists()).toBe(false)
    await s.save()
    const payload = api.createFilm.mock.calls[0][0].styles[0]
    expect(payload.colorNo).toBe('RED'); expect(payload).not.toHaveProperty('inkNo'); expect(payload).not.toHaveProperty('inkMaterialId')
    expect(api.updateStyle).toHaveBeenCalledWith(6, expect.objectContaining({ colorNo: 'RED', imageFileId: 70 }))
    expect(api.updateStyle.mock.calls[0][1]).not.toHaveProperty('inkNo')
  })
  it('菲林档案编辑现有样式保留历史，新添样式只保存色号', async () => {
    const w = await film('edit'), s = state(w)
    await s.openStyleEdit(s.rows[0]); await flushPromises()
    expect(w.findComponent(InkInput).exists()).toBe(false); expect(w.text()).toContain('历史墨 （只读）')
    s.styleEdit.name = '改名'; await s.saveStyleEdit()
    expect(api.updateStyle).toHaveBeenCalledWith(5, expect.objectContaining({ inkNo: ' 历史墨 ', inkMaterialId: 99 }))
    s.addStyleRow(); s.rows[1].name = '背面'; s.rows[1].colorNo = 'BLUE'; await s.save()
    expect(api.updateFilm).toHaveBeenCalledWith(1, expect.objectContaining({ styles: [{ styleId: 5 }, expect.objectContaining({ name: '背面', colorNo: 'BLUE' })] }))
    expect(api.updateFilm.mock.calls[0][1].styles[1]).not.toHaveProperty('inkNo')
  })
})
