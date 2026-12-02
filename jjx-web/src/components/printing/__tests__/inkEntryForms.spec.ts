import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import Styles from '@/views/product/film/model/styles/index.vue'
import FilmFormDialog from '@/views/product/film/model/films/components/FilmFormDialog.vue'
import InkInput from '../InkInput.vue'
import { StyleStatusEnum } from '@/enums/product/film'
const api = vi.hoisted(() => ({ styles: vi.fn(), films: vi.fn(), createStyle: vi.fn(), updateStyle: vi.fn(),
  styleEditable: vi.fn(), filmDetail: vi.fn(), createFilm: vi.fn(), updateFilm: vi.fn() }))
const attachment = vi.hoisted(() => ({ upload: vi.fn(), downloadUrl: vi.fn(() => '/image') }))
vi.mock('@/api/product/film', () => ({ filmModelApi: api }))
vi.mock('@/api/system/attachment', () => ({ attachmentApi: attachment }))
vi.mock('@/api/product', () => ({ listProductPage: vi.fn(async () => ({ data: { records: [] } })), searchProduct: vi.fn() }))
vi.mock('@/components/print/PrintFieldAutocomplete.vue', () => ({ default: { props: ['modelValue', 'field'], template: '<input :data-field="field" :value="modelValue" @input="$emit(\'update:modelValue\', $event.target.value)" />' } }))
const wrappers: ReturnType<typeof mount>[] = []
const global = { directives: { loading: {} }, stubs: { ElDialog: { props: ['modelValue'], template: '<aside v-if="modelValue"><slot/><slot name="footer"/></aside>' } } }
const state = (w: ReturnType<typeof mount>) => (w.vm as any).$.setupState
const oldStyle = () => ({ styleId: 5, styleNo: 'ST5', name: '正面', colorNo: 'RED', inkNo: ' 历史墨 ', inkMaterialId: 99, revision: 2, status: StyleStatusEnum.DRAFT.value })
beforeEach(() => {
  vi.clearAllMocks()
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
describe('样式和菲林档案按色号录入，历史油墨只读', () => {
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
  it('样式编辑只读展示并原样保留旧元数据，修改其他字段不会清空历史', async () => {
    const w = await styles(), s = state(w)
    await s.openEdit(oldStyle()); await flushPromises()
    expect(w.findComponent(InkInput).exists()).toBe(false); expect(w.text()).toContain('历史墨 （只读）')
    s.form.name = '改名'; await s.save()
    expect(api.updateStyle).toHaveBeenCalledWith(5, expect.objectContaining({ name: '改名', inkNo: ' 历史墨 ', inkMaterialId: 99, expectedRevision: 2 }))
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
