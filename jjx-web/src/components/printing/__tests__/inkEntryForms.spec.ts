import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import Styles from '@/views/product/film/model/styles/index.vue'
import FilmFormDialog from '@/views/product/film/model/films/components/FilmFormDialog.vue'
import AppDialog from '@/components/common-ui/AppDialog.vue'
import StyleFormDialog from '@/views/product/film/model/components/StyleFormDialog.vue'
import InkInput from '../InkInput.vue'
import { StyleStatusEnum } from '@/enums/product/film'
const api = vi.hoisted(() => ({ styles: vi.fn(), films: vi.fn(), createStyle: vi.fn(), updateStyle: vi.fn(),
  styleDetail: vi.fn(), styleEditable: vi.fn(), deleteStyle: vi.fn(), filmDetail: vi.fn(), createFilm: vi.fn(),
  createFilmWithFiles: vi.fn(), deleteFilm: vi.fn(), changeFilmStatus: vi.fn(), updateFilm: vi.fn() }))
const messages = vi.hoisted(() => ({ confirm: vi.fn(), success: vi.fn(), error: vi.fn(), warning: vi.fn() }))
vi.mock('element-plus', async original => ({ ...await original<typeof import('element-plus')>(),
  ElMessageBox: { confirm: messages.confirm }, ElMessage: messages }))
const attachment = vi.hoisted(() => ({ upload: vi.fn(), downloadUrl: vi.fn(() => '/image') }))
vi.mock('@/api/product/film', () => ({ filmModelApi: api }))
vi.mock('@/api/system/attachment', () => ({ attachmentApi: attachment }))
vi.mock('@/api/product', () => ({ listProductPage: vi.fn(async () => ({ data: { records: [] } })), searchProduct: vi.fn() }))
vi.mock('@/components/print/PrintFieldAutocomplete.vue', () => ({ default: { props: ['modelValue', 'field'], template: '<input :data-field="field" :value="modelValue" @input="$emit(\'update:modelValue\', $event.target.value)" />' } }))
const wrappers: ReturnType<typeof mount>[] = []
const global = { directives: { loading: {}, hasPermi: {} }, stubs: { ElDialog: { props: ['modelValue', 'width'], template: '<aside v-if="modelValue"><slot name="header"/><slot/><slot name="footer"/></aside>' } } }
const state = (w: ReturnType<typeof mount>) => (w.vm as any).$.setupState
const editor = (w: ReturnType<typeof mount>) => state(w.findComponent(StyleFormDialog) as any)
const oldStyle = () => ({ styleId: 5, styleNo: 'ST5', name: '正面', colorNo: 'RED', inkNo: ' 历史墨 ', inkMaterialId: 99, revision: 2, status: StyleStatusEnum.DRAFT.value, productId: 777 })
beforeEach(() => {
  vi.clearAllMocks()
  vi.stubGlobal('URL', class extends globalThis.URL {
    static createObjectURL = vi.fn(() => 'blob:style-preview')
    static revokeObjectURL = vi.fn()
  })
  messages.confirm.mockResolvedValue('confirm')
  api.deleteStyle.mockResolvedValue({ data: null })
  api.styles.mockResolvedValue({ data: { records: [oldStyle()], total: 1 } })
  api.films.mockResolvedValue({ data: { records: [] } })
  api.styleDetail.mockResolvedValue({ data: { ...oldStyle(), filmIds: [], films: [] } })
  api.styleEditable.mockResolvedValue({ data: { editable: true } })
  api.createStyle.mockResolvedValue({ data: { styleId: 6 } })
  api.updateStyle.mockResolvedValue({ data: {} })
  api.filmDetail.mockResolvedValue({ data: { filmId: 1, revision: 0, name: '档案', styles: [oldStyle()] } })
  api.createFilm.mockResolvedValue({ data: { filmId: 2, styleIds: [6] } })
  api.createFilmWithFiles.mockResolvedValue({ data: { filmId: 2, styleIds: [6] } })
  api.updateFilm.mockResolvedValue({ data: { styleIds: [] } })
  attachment.upload.mockResolvedValue({ data: 70 })
})
afterEach(() => { wrappers.splice(0).forEach(w => w.unmount()); vi.unstubAllGlobals() })
async function styles() { const w = mount(Styles, { global }); wrappers.push(w); await flushPromises(); return w }
async function film(mode: 'create' | 'edit' = 'create') {
  const w = mount(FilmFormDialog, { props: { modelValue: false, mode, film: { filmId: 1 } }, global })
  wrappers.push(w); await w.setProps({ modelValue: true }); await flushPromises(); return w
}
describe('样式共用编辑器、删除与档案色号录入', () => {
  for (const entry of ['主列表', '新建档案', '编辑档案'] as const) {
    async function enter() {
      const w = entry === '主列表' ? await styles() : await film(entry === '新建档案' ? 'create' : 'edit')
      const s = state(w)
      const open = async () => {
        if (entry === '主列表') await s.openEdit(oldStyle())
        else await s.openStyleEdit(oldStyle())
        await flushPromises()
      }
      return { w, s, open }
    }
    it(`${entry}同一表单支持完整详情、换图、保存和重开回显`, async () => {
      let persisted: any = { ...oldStyle(), revision: 4, imageFileId: 90, productId: 777,
        productCode: 'P777', productName: '已有产品', filmIds: [101, 205],
        films: [{ filmId: 101, filmNo: 'F101' }, { filmId: 205, filmNo: 'F205' }] }
      api.styleDetail.mockImplementation(async () => ({ data: structuredClone(persisted) }))
      api.updateStyle.mockImplementation(async (_id, payload) => {
        persisted = { ...persisted, ...payload, revision: persisted.revision + 1 }
        return { data: structuredClone(persisted) }
      })
      const { w, s, open } = await enter(); await open()
      const e = editor(w), dialog = w.findComponent(StyleFormDialog)
      for (const label of ['样式图片', '名称', '色号', '印法 / 要求', '色版备注', '目数', '状态', '产品', '菲林']) expect(dialog.text()).toContain(label)
      expect(dialog.text()).not.toContain('历史油墨记录')
      expect(e.form.filmIds).toEqual([101, 205]); expect(e.films.map((row: any) => row.filmId)).toEqual([101, 205])
      expect(e.products[0].productName).toBe('已有产品'); expect(e.form.revision).toBe(4)
      e.form.name = '统一改名'; e.form.colorNo = 'BLUE'
      e.onFileChange({ raw: new File(['new'], 'new.png', { type: 'image/png' }) })
      await e.save(); await flushPromises()
      expect(api.updateStyle).toHaveBeenLastCalledWith(5, expect.objectContaining({ name: '统一改名', imageFileId: 70,
        productId: 777, filmIds: [101, 205], expectedRevision: 4, clearImage: false }))
      if (entry !== '主列表') expect(s.rows.find((row: any) => row.styleId === 5).imageFileId).toBe(70)
      await open()
      expect(e.form.name).toBe('统一改名'); expect(e.form.imageFileId).toBe(70)
      expect(e.form.revision).toBe(5); expect(e.form.filmIds).toEqual([101, 205])
    })
    it(`${entry}移图和保存失败保留输入，重试仍带原关联与版本`, async () => {
      api.styleDetail.mockResolvedValue({ data: { ...oldStyle(), imageFileId: 90, filmIds: [205], films: [{ filmId: 205, filmNo: 'F205' }] } })
      const { w, open } = await enter(); await open()
      const e = editor(w)
      e.clearImage(); e.form.name = '失败后保留'
      api.updateStyle.mockRejectedValueOnce(new Error('版本冲突'))
      await e.save()
      expect(e.dialogVisible).toBe(true); expect(e.form.name).toBe('失败后保留')
      expect(messages.error).toHaveBeenCalledWith('版本冲突')
      await e.save()
      expect(api.updateStyle).toHaveBeenLastCalledWith(5, expect.objectContaining({ clearImage: true, filmIds: [205], expectedRevision: 2 }))
    })
    it(`${entry}统一处理编辑锁定的取消与复制，不改写原样式`, async () => {
      api.styleEditable.mockResolvedValue({ data: { editable: false, reason: '已启用不可编辑' } })
      const { w, open } = await enter()
      messages.confirm.mockRejectedValueOnce('cancel'); await open()
      const e = editor(w); expect(e.dialogVisible).toBe(false)
      await open()
      expect(e.form.styleId).toBe(0); expect(e.form.name).toContain('副本')
      expect(e.form.inkNo).toBe(''); expect(e.form.status).toBe(StyleStatusEnum.DRAFT.value)
      await e.save()
      expect(api.createStyle).toHaveBeenCalledTimes(1); expect(api.updateStyle).not.toHaveBeenCalled()
    })
  }
  it('档案内解除当前关联后父表单同步移除，不在再次保存时加回', async () => {
    api.styleDetail.mockResolvedValue({ data: { ...oldStyle(), filmIds: [1, 205], films: [{ filmId: 1, filmNo: 'F1' }, { filmId: 205, filmNo: 'F205' }] } })
    const w = await film('edit'), s = state(w)
    await s.openStyleEdit(oldStyle()); await flushPromises()
    const e = editor(w); e.form.filmIds = [205]
    await e.save()
    expect(s.rows.some((row: any) => row.styleId === 5)).toBe(false)
    expect(api.updateStyle).toHaveBeenCalledWith(5, expect.objectContaining({ filmIds: [205] }))
  })
  it('快速切换样式时忽略迟到详情，详情失败不打开残留表单', async () => {
    const w = await styles(), s = state(w)
    let finish!: (value: any) => void
    api.styleDetail.mockReturnValueOnce(new Promise(resolve => { finish = resolve }))
    const first = s.openEdit(oldStyle())
    api.styleDetail.mockResolvedValueOnce({ data: { ...oldStyle(), styleId: 8, name: '第二样式', filmIds: [] } })
    await s.openEdit({ styleId: 8 }); finish({ data: { ...oldStyle(), filmIds: [] } }); await first
    const e = editor(w); expect(e.form.styleId).toBe(8)
    api.styleDetail.mockRejectedValueOnce(new Error('详情失败'))
    await s.openEdit(oldStyle()); expect(e.dialogVisible).toBe(false)
    expect(messages.error).toHaveBeenCalledWith('详情失败')
  })
  it('共用表单校验名称，新增后上传失败的重试不重复建样式', async () => {
    const w = await styles(), s = state(w)
    s.openCreate(); await flushPromises()
    const e = editor(w); e.form.productId = 777
    await e.save(); expect(api.createStyle).not.toHaveBeenCalled()
    expect(messages.warning).toHaveBeenCalledWith('请填写样式名称')
    e.form.name = '带图片的新样式'
    e.onFileChange({ raw: new File(['image'], 'image.png', { type: 'image/png' }) })
    attachment.upload.mockRejectedValueOnce(new Error('上传失败'))
    await e.save()
    expect(e.dialogVisible).toBe(true); expect(e.form.styleId).toBe(6)
    await e.save()
    expect(api.createStyle).toHaveBeenCalledTimes(1)
    expect(api.updateStyle).toHaveBeenCalledWith(6, expect.objectContaining({ imageFileId: 70, expectedRevision: 0 }))
  })
  it('关闭档案时撤销待回详情，避免样式编辑弹窗迟到后自行打开', async () => {
    const w = await film('edit'), s = state(w)
    let finish!: (value: any) => void
    api.styleDetail.mockReturnValueOnce(new Promise(resolve => { finish = resolve }))
    const opening = s.openStyleEdit(oldStyle())
    await w.setProps({ modelValue: false })
    finish({ data: { ...oldStyle(), filmIds: [] } }); await opening
    expect(editor(w).dialogVisible).toBe(false)
  })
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
      expect(dialog.findComponent(global.stubs.ElDialog).props('width')).toBe('min(1180px, 96vw)')
      expect(dialog.find('button[aria-label="最大化"]').exists()).toBe(true)
      expect(s.form.name).toBe('未保存档案')
    })
    it(`${mode}档案只挑选可用样式：草稿/已启用可勾、停用不可勾，防重并提交样式ID`, async () => {
      const w = await film(mode), s = state(w)
      const options = [StyleStatusEnum.DRAFT.value, StyleStatusEnum.ACTIVE.value, StyleStatusEnum.DISABLED.value]
        .map((status, index) => ({ ...oldStyle(), styleId: 20 + index, status }))
      api.styles.mockResolvedValueOnce({ data: { records: options, total: 3 } })
      s.openStylePicker(); await flushPromises()
      for (const row of s.pickRows) expect(s.canPickStyle(row)).toBe(row.status !== StyleStatusEnum.DISABLED.value)
      s.onPickSelection(s.pickRows); s.confirmPick(); await flushPromises()
      for (const row of options) expect(s.canPickStyle(row)).toBe(false)
      expect(s.rows.filter((row: any) => row.styleId >= 20).map((row: any) => row.styleId)).toEqual([20, 21])
      s.onPickSelection(options); s.confirmPick(); await flushPromises()
      expect(s.rows.filter((row: any) => row.styleId >= 20)).toHaveLength(2)
      if (mode === 'create') {
        s.rows.splice(0, 1)
        s.form.designFile = new File(['design'], 'design.png', { type: 'image/png' })
      }
      await s.save()
      const payload = mode === 'create'
        ? JSON.parse(String((api.createFilmWithFiles.mock.calls[0][0] as FormData).get('command')))
        : api.updateFilm.mock.calls[0][1]
      expect(payload.styles.filter((row: any) => row.styleId >= 20)).toEqual([{ styleId: 20 }, { styleId: 21 }])
    })
  }
  it('样式新增与复制保留色号，新建请求不带旧油墨字段', async () => {
    const w = await styles(), s = state(w)
    s.openCreate(); await flushPromises(); const e = editor(w); e.form.name = '新样式'; e.form.colorNo = 'BLUE'; e.form.productId = 777
    expect(w.findComponent(InkInput).exists()).toBe(false)
    await e.save(); expect(api.createStyle).toHaveBeenLastCalledWith(expect.objectContaining({ name: '新样式', colorNo: 'BLUE' }))
    expect(api.createStyle.mock.calls.at(-1)![0]).not.toHaveProperty('inkMaterialId')
    s.copyAsNew(oldStyle()); await flushPromises()
    expect(e.form.colorNo).toBe('RED'); expect(e.form.inkNo).toBe('')
    await e.save(); expect(api.createStyle.mock.calls.at(-1)![0]).not.toHaveProperty('inkNo')
  })
  it('样式列表和编辑不展示历史油墨，修改其他字段不清理数据库历史', async () => {
    const w = await styles(), s = state(w)
    await s.openEdit(oldStyle()); await flushPromises()
    expect(w.findComponent(InkInput).exists()).toBe(false)
    expect(w.text()).not.toContain('历史墨'); expect(w.text()).not.toContain('历史油墨记录')
    const e = editor(w); e.form.name = '改名'; await e.save()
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
  it('菲林新建把设计图与样式图片并入同一请求，不再逐行补传', async () => {
    const w = await film(), s = state(w)
    s.copyStyleRow(oldStyle()); s.rows.splice(0, 1)
    s.rows[0].productId = 1
    s.form.designFile = new File(['design'], 'design.png', { type: 'image/png' })
    s.rows[0].image = { file: new File(['style'], 'style.png', { type: 'image/png' }) }
    await flushPromises(); expect(w.findComponent(InkInput).exists()).toBe(false)
    await s.save()
    const body = api.createFilmWithFiles.mock.calls[0][0] as FormData
    const command = JSON.parse(String(body.get('command')))
    const payload = command.styles[0]
    expect(payload.colorNo).toBe('RED'); expect(payload).not.toHaveProperty('inkNo'); expect(payload).not.toHaveProperty('inkMaterialId')
    expect(body.get('design')).toBeInstanceOf(File)
    expect(body.getAll('images')).toHaveLength(1)
    expect(JSON.parse(String(body.get('imageSlots')))).toEqual([0])
    expect(attachment.upload).not.toHaveBeenCalled()
    expect(api.updateStyle).not.toHaveBeenCalled()
  })
  it('菲林档案编辑现有样式保留历史，新添样式只保存色号', async () => {
    const w = await film('edit'), s = state(w)
    await s.openStyleEdit(s.rows[0]); await flushPromises()
    expect(w.findComponent(InkInput).exists()).toBe(false); expect(w.findComponent(StyleFormDialog).text()).not.toContain('历史油墨记录')
    const e = editor(w); e.form.name = '改名'; await e.save()
    expect(api.updateStyle).toHaveBeenCalledWith(5, expect.objectContaining({ inkNo: ' 历史墨 ', inkMaterialId: 99 }))
    s.addStyleRow(); s.rows[1].name = '背面'; s.rows[1].colorNo = 'BLUE'; s.rows[1].productId = 1; await s.save()
    expect(api.updateFilm).toHaveBeenCalledWith(1, expect.objectContaining({ styles: [{ styleId: 5 }, expect.objectContaining({ name: '背面', colorNo: 'BLUE' })] }))
    expect(api.updateFilm.mock.calls[0][1].styles[1]).not.toHaveProperty('inkNo')
  })
})
